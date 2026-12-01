"""Versiones paralelas de la simulación.

Niveles implementados (ver sección 4 de CLAUDE.md):
  1. Paralelismo de tareas  -> escenarios Monte Carlo independientes (Pool).
  2. Paralelismo de datos   -> agentes de UN escenario repartidos en chunks.
  3. Reducción              -> combinar resultados parciales de cada proceso.
  4. Memoria compartida     -> arreglo de elevaciones compartido entre
                                workers sin copiarlo en cada tarea.

En Windows el método de arranque de multiprocessing es 'spawn': cada worker
reimporta este módulo, por eso las funciones usadas por el Pool están a nivel
de módulo (deben ser importables) y el grafo se carga UNA vez por worker en el
`initializer`, no en cada tarea.
"""
from __future__ import annotations

import os
from concurrent.futures import ProcessPoolExecutor
from multiprocessing import shared_memory

import numpy as np

from . import grafo as grafo_mod
from .simulacion import (
    TIEMPO_TSUNAMI_MIN_DEFAULT,
    _calles_bloqueadas,
    _parametros_escenario,
    calcular_trayectorias,
    simular_escenario_rapido,
)
from .agentes import generar_agentes, nodos_en_riesgo

# Estado por proceso worker, poblado una sola vez por `_init_worker*`.
_WORKER: dict = {}


def _n_procesos_validos(n_procesos):
    cpus = os.cpu_count() or 1
    return max(1, min(n_procesos or cpus, cpus))


# --------------------------------------------------------------------------
# Nivel 1 + 4: escenarios Monte Carlo en paralelo, con el arreglo de
# elevaciones compartido entre procesos (no copiado por tarea).
# --------------------------------------------------------------------------

def _init_worker_montecarlo(data_dir, ids_shm_name, elev_shm_name, n_nodos):
    # Carga liviana (pickle, sin importar osmnx) una sola vez por worker.
    G = grafo_mod.cargar_grafo_simple(data_dir)

    shm_ids = shared_memory.SharedMemory(name=ids_shm_name)
    shm_elev = shared_memory.SharedMemory(name=elev_shm_name)
    ids = np.ndarray((n_nodos,), dtype=np.int64, buffer=shm_ids.buf)
    elev = np.ndarray((n_nodos,), dtype=np.float64, buffer=shm_elev.buf)

    elevaciones = {int(i): float(e) for i, e in zip(ids, elev)}
    import networkx as nx

    nx.set_node_attributes(G, elevaciones, "elev")
    nodos_seguros = {
        n for n, e in elevaciones.items() if e >= grafo_mod.COTA_SEGURA_M and n in G.nodes
    }

    _WORKER["G"] = G
    _WORKER["nodos_seguros"] = nodos_seguros
    # Mantener las referencias vivas: si se recolectan, el buffer se invalida.
    _WORKER["_shm_ids"] = shm_ids
    _WORKER["_shm_elev"] = shm_elev


def _correr_escenario(args):
    seed, n_agentes, tiempo_tsunami_min = args
    return simular_escenario_rapido(
        _WORKER["G"], _WORKER["nodos_seguros"], seed, n_agentes, tiempo_tsunami_min
    )


def _reducir(resultados: list) -> dict:
    """Combina los resultados de cada escenario/proceso en un único agregado
    (nivel 3: reducción)."""
    n_agentes_total = sum(r["n_agentes"] for r in resultados)
    n_no_alcanzo_total = sum(r["n_no_alcanzo"] for r in resultados)
    tiempos = (
        np.concatenate([r["tiempos_llegada_min"] for r in resultados])
        if resultados
        else np.array([])
    )

    grid: dict = {}
    for r in resultados:
        for celda, (tot, fallo) in r["grid"].items():
            acc = grid.setdefault(celda, [0, 0])
            acc[0] += tot
            acc[1] += fallo

    return {
        "n_escenarios": len(resultados),
        "n_agentes_total": n_agentes_total,
        "n_no_alcanzo_total": n_no_alcanzo_total,
        "pct_no_alcanzo": (n_no_alcanzo_total / n_agentes_total) if n_agentes_total else 0.0,
        "tiempos_llegada_min": tiempos,
        "grid": grid,
    }


def ejecutar_monte_carlo_secuencial(
    G,
    nodos_seguros,
    n_escenarios: int,
    n_agentes: int,
    master_seed: int = 0,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
    mostrar_progreso: bool = False,
) -> dict:
    """Línea base: mismo cálculo que la versión paralela, sin Pool."""
    from tqdm import tqdm

    semillas = np.random.SeedSequence(master_seed).spawn(n_escenarios)
    iterador = tqdm(semillas, disable=not mostrar_progreso, desc="secuencial")
    resultados = [
        simular_escenario_rapido(G, nodos_seguros, s, n_agentes, tiempo_tsunami_min)
        for s in iterador
    ]
    return _reducir(resultados)


def ejecutar_monte_carlo_paralelo(
    data_dir,
    elevaciones: dict,
    n_escenarios: int,
    n_agentes: int,
    n_procesos: int | None = None,
    master_seed: int = 0,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
    chunksize: int | None = None,
    mostrar_progreso: bool = False,
) -> dict:
    """Misma simulación Monte Carlo, repartiendo los escenarios entre
    `n_procesos` procesos (nivel 1) y combinando resultados al final
    (nivel 3), usando el arreglo de elevaciones en memoria compartida
    (nivel 4) para que cada worker lo adjunte sin copiarlo.

    Usa la MISMA `SeedSequence` maestra que la versión secuencial, así que
    para el mismo `master_seed` ambas dan resultados idénticos sin importar
    cuántos procesos ni en qué orden terminen las tareas.
    """
    n_procesos = _n_procesos_validos(n_procesos)

    ids = np.array(list(elevaciones.keys()), dtype=np.int64)
    elev_arr = np.array([elevaciones[int(i)] for i in ids], dtype=np.float64)
    n_nodos = len(ids)

    shm_ids = shared_memory.SharedMemory(create=True, size=max(ids.nbytes, 1))
    shm_elev = shared_memory.SharedMemory(create=True, size=max(elev_arr.nbytes, 1))
    np.ndarray(ids.shape, dtype=np.int64, buffer=shm_ids.buf)[:] = ids
    np.ndarray(elev_arr.shape, dtype=np.float64, buffer=shm_elev.buf)[:] = elev_arr

    semillas = np.random.SeedSequence(master_seed).spawn(n_escenarios)
    tareas = [(s, n_agentes, tiempo_tsunami_min) for s in semillas]
    if chunksize is None:
        chunksize = max(1, len(tareas) // (n_procesos * 4))

    from tqdm import tqdm

    try:
        with ProcessPoolExecutor(
            max_workers=n_procesos,
            initializer=_init_worker_montecarlo,
            initargs=(str(data_dir), shm_ids.name, shm_elev.name, n_nodos),
        ) as executor:
            iterador = tqdm(
                executor.map(_correr_escenario, tareas, chunksize=chunksize),
                total=len(tareas), disable=not mostrar_progreso, desc=f"paralelo x{n_procesos}",
            )
            resultados = list(iterador)
    finally:
        shm_ids.close()
        shm_ids.unlink()
        shm_elev.close()
        shm_elev.unlink()

    return _reducir(resultados)


# --------------------------------------------------------------------------
# Nivel 2: UN escenario grande, agentes repartidos en chunks entre procesos
# (paralelismo de datos), con reducción final por concatenación.
# --------------------------------------------------------------------------

def _init_worker_grafo(data_dir):
    _WORKER["G"] = grafo_mod.cargar_grafo_simple(data_dir)


def _procesar_chunk_detallado(args):
    agentes_chunk, rutas_chunk, tiempos_seg = args
    return calcular_trayectorias(_WORKER["G"], agentes_chunk, rutas_chunk, tiempos_seg)


def simular_agentes_por_chunks(
    data_dir,
    G,
    nodos_seguros,
    seed,
    n_agentes: int,
    n_procesos: int | None = None,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
    paso_seg: float = 20.0,
) -> dict:
    """Simulación detallada (trayectorias paso a paso) de un único escenario,
    repartiendo los agentes en `n_procesos` chunks. Cada worker solo recibe
    su porción de agentes y las rutas que realmente necesita (no el grafo
    completo por tarea: el grafo se carga una vez por worker en el
    `initializer`, igual que en el Monte Carlo)."""
    n_procesos = _n_procesos_validos(n_procesos)
    rng = np.random.default_rng(seed)

    params = _parametros_escenario(rng)
    aristas_bloqueadas = _calles_bloqueadas(G, params["pct_bloqueo"], rng)
    _, rutas = grafo_mod.rutas_a_zona_segura(G, nodos_seguros, aristas_bloqueadas or None)

    candidatos = nodos_en_riesgo(G)
    agentes = generar_agentes(
        G,
        n_agentes,
        rng,
        pct_movilidad_reducida=params["pct_movilidad_reducida"],
        hora_dia=params["hora_dia"],
        reaccion_media_min=params["reaccion_media_min"],
        nodos_candidatos=candidatos,
    )

    n_pasos = int((tiempo_tsunami_min * 60) // paso_seg) + 1
    tiempos_seg = np.arange(n_pasos) * paso_seg

    indices_chunks = np.array_split(np.arange(len(agentes)), n_procesos)
    tareas = []
    for idx in indices_chunks:
        chunk_df = agentes.iloc[idx].reset_index(drop=True)
        nodos_unicos = set(chunk_df["nodo_origen"].tolist())
        # Si quedó desconectado por un bloqueo, el agente simplemente no se
        # mueve (ruta de un solo nodo): no todo nodo tiene entrada en `rutas`.
        rutas_chunk = {n: rutas.get(n, [n]) for n in nodos_unicos}
        tareas.append((chunk_df, rutas_chunk, tiempos_seg))

    with ProcessPoolExecutor(
        max_workers=n_procesos, initializer=_init_worker_grafo, initargs=(str(data_dir),)
    ) as executor:
        partes = list(executor.map(_procesar_chunk_detallado, tareas))

    trayectorias = np.concatenate(partes, axis=0)  # reducción: concatenar

    return {
        "params": params,
        "tiempos_seg": tiempos_seg,
        "trayectorias": trayectorias,
        "agentes": agentes,
        "nodos_seguros": nodos_seguros,
    }
