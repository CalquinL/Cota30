"""Lógica de un escenario de evacuación: versión rápida (vectorizada, para
Monte Carlo a escala) y versión detallada (trayectorias paso a paso, para
animación y para la demo de paralelismo por chunks de agentes)."""
from __future__ import annotations

import math

import numpy as np

from .agentes import _distancia_aprox_m, generar_agentes, nodos_en_riesgo
from .grafo import CENTRO_CIVICO, distancias_a_zona_segura, rutas_a_zona_segura

TIEMPO_TSUNAMI_MIN_DEFAULT = 20.0
GRID_SIZE_M_DEFAULT = 150.0

# Rangos de los parámetros que varían por escenario Monte Carlo (sección 3.4).
RANGO_REACCION_MEDIA_MIN = (2.0, 8.0)
RANGO_PCT_MOVILIDAD_REDUCIDA = (0.05, 0.25)
RANGO_PCT_BLOQUEO = (0.0, 0.08)


def _parametros_escenario(rng: np.random.Generator) -> dict:
    return {
        "reaccion_media_min": rng.uniform(*RANGO_REACCION_MEDIA_MIN),
        "pct_movilidad_reducida": rng.uniform(*RANGO_PCT_MOVILIDAD_REDUCIDA),
        "pct_bloqueo": rng.uniform(*RANGO_PCT_BLOQUEO),
        "hora_dia": "dia" if rng.random() < 0.5 else "noche",
    }


def _calles_bloqueadas(G, pct_bloqueo: float, rng: np.random.Generator) -> list:
    if pct_bloqueo <= 0:
        return []
    aristas = list(G.edges())
    n_bloq = int(len(aristas) * pct_bloqueo)
    if n_bloq == 0:
        return []
    idx = rng.choice(len(aristas), size=n_bloq, replace=False)
    return [aristas[i] for i in idx]


def _celda_grid(G, nodo, grid_size_m: float) -> tuple:
    lat0, lon0 = CENTRO_CIVICO
    lat, lon = G.nodes[nodo]["y"], G.nodes[nodo]["x"]
    m_por_grado_lat = 111_320.0
    m_por_grado_lon = 111_320.0 * math.cos(math.radians(lat0))
    x = (lon - lon0) * m_por_grado_lon
    y = (lat - lat0) * m_por_grado_lat
    return (int(x // grid_size_m), int(y // grid_size_m))


def simular_escenario_rapido(
    G,
    nodos_seguros: set,
    seed,
    n_agentes: int,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
    grid_size_m: float = GRID_SIZE_M_DEFAULT,
) -> dict:
    """Corre un escenario Monte Carlo completo: sortea sus parámetros, calcula
    la distancia de cada nodo a la zona segura con UN solo Dijkstra
    multi-fuente (no uno por agente), genera agentes y calcula de forma
    vectorizada (numpy) si cada uno alcanza o no la zona segura a tiempo."""
    rng = np.random.default_rng(seed)
    params = _parametros_escenario(rng)

    aristas_bloqueadas = _calles_bloqueadas(G, params["pct_bloqueo"], rng)
    distancias = distancias_a_zona_segura(G, nodos_seguros, aristas_bloqueadas or None)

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

    dist_m = np.array([distancias[n] for n in agentes["nodo_origen"]])
    with np.errstate(divide="ignore", invalid="ignore"):
        tiempo_viaje_min = (dist_m / agentes["velocidad_mps"].to_numpy()) / 60.0
    tiempo_llegada_min = agentes["t_reaccion_min"].to_numpy() + tiempo_viaje_min

    no_alcanzo = ~np.isfinite(tiempo_llegada_min) | (tiempo_llegada_min > tiempo_tsunami_min)

    # Acumulador por celda de grilla espacial (para el mapa de calor), agregable
    # entre escenarios con una simple suma (paso de reducción).
    grid: dict[tuple, list] = {}
    celdas = [_celda_grid(G, n, grid_size_m) for n in agentes["nodo_origen"]]
    for celda, fallo in zip(celdas, no_alcanzo):
        tot_fallo = grid.setdefault(celda, [0, 0])
        tot_fallo[0] += 1
        tot_fallo[1] += int(fallo)

    return {
        "params": params,
        "n_agentes": int(n_agentes),
        "n_no_alcanzo": int(no_alcanzo.sum()),
        "tiempos_llegada_min": tiempo_llegada_min[~no_alcanzo],
        "grid": grid,
    }


def simular_escenario_secuencial_naive(G, nodos_seguros, seed, n_agentes, tiempo_tsunami_min=TIEMPO_TSUNAMI_MIN_DEFAULT):
    """Variante de referencia que corre un Dijkstra POR AGENTE (sin el truco
    multi-fuente) solo para comparar el costo contra `simular_escenario_rapido`
    (experimento sugerido en la sección 4 del CLAUDE.md)."""
    import networkx as nx

    rng = np.random.default_rng(seed)
    params = _parametros_escenario(rng)
    aristas_bloqueadas = _calles_bloqueadas(G, params["pct_bloqueo"], rng)
    H = G.copy() if aristas_bloqueadas else G
    if aristas_bloqueadas:
        H.remove_edges_from(aristas_bloqueadas)

    candidatos = nodos_en_riesgo(G)
    agentes = generar_agentes(
        G, n_agentes, rng,
        pct_movilidad_reducida=params["pct_movilidad_reducida"],
        hora_dia=params["hora_dia"],
        reaccion_media_min=params["reaccion_media_min"],
        nodos_candidatos=candidatos,
    )

    n_no_alcanzo = 0
    for nodo, vel, treac in zip(agentes["nodo_origen"], agentes["velocidad_mps"], agentes["t_reaccion_min"]):
        mejor = math.inf
        for s in nodos_seguros:
            if not H.has_node(s):
                continue
            try:
                d = nx.shortest_path_length(H, nodo, s, weight="length")
            except nx.NetworkXNoPath:
                continue
            if d < mejor:
                mejor = d
        tiempo = treac + (mejor / vel) / 60.0 if math.isfinite(mejor) else math.inf
        if tiempo > tiempo_tsunami_min:
            n_no_alcanzo += 1
    return {"n_agentes": int(n_agentes), "n_no_alcanzo": n_no_alcanzo}


def _posicion_en_ruta(G, ruta: list, dist_recorrida: float):
    """Posición (lon, lat) interpolada a lo largo de `ruta` tras recorrer
    `dist_recorrida` metros desde el inicio."""
    if dist_recorrida <= 0 or len(ruta) == 1:
        n0 = ruta[0]
        return G.nodes[n0]["x"], G.nodes[n0]["y"]

    acumulado = 0.0
    for a, b in zip(ruta[:-1], ruta[1:]):
        length = G[a][b]["length"]
        if acumulado + length >= dist_recorrida:
            frac = 0 if length == 0 else (dist_recorrida - acumulado) / length
            xa, ya = G.nodes[a]["x"], G.nodes[a]["y"]
            xb, yb = G.nodes[b]["x"], G.nodes[b]["y"]
            return xa + frac * (xb - xa), ya + frac * (yb - ya)
        acumulado += length

    n_final = ruta[-1]
    return G.nodes[n_final]["x"], G.nodes[n_final]["y"]


def simular_escenario_detallado(
    G,
    nodos_seguros: set,
    seed,
    n_agentes: int,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
    paso_seg: float = 20.0,
) -> dict:
    """Variante 'pesada' (paso a paso) de un escenario: para cada agente
    calcula su posición (lon, lat) en cada instante de tiempo, para animar la
    evacuación. Pensada para un único escenario 'foco' con muchos agentes,
    paralelizable por chunks de agentes (ver src/paralelo.py)."""
    rng = np.random.default_rng(seed)
    params = _parametros_escenario(rng)
    aristas_bloqueadas = _calles_bloqueadas(G, params["pct_bloqueo"], rng)
    distancias, rutas = rutas_a_zona_segura(G, nodos_seguros, aristas_bloqueadas or None)

    candidatos = nodos_en_riesgo(G)
    agentes = generar_agentes(
        G, n_agentes, rng,
        pct_movilidad_reducida=params["pct_movilidad_reducida"],
        hora_dia=params["hora_dia"],
        reaccion_media_min=params["reaccion_media_min"],
        nodos_candidatos=candidatos,
    )

    n_pasos = int((tiempo_tsunami_min * 60) // paso_seg) + 1
    tiempos_seg = np.arange(n_pasos) * paso_seg

    trayectorias = calcular_trayectorias(G, agentes, rutas, tiempos_seg)

    return {
        "params": params,
        "tiempos_seg": tiempos_seg,
        "trayectorias": trayectorias,  # (n_agentes, n_pasos, 2) -> (lon, lat)
        "agentes": agentes,
        "nodos_seguros": nodos_seguros,
    }


def calcular_trayectorias(G, agentes, rutas: dict, tiempos_seg: np.ndarray) -> np.ndarray:
    """Para cada agente (fila de `agentes`), su posición (lon, lat) en cada
    instante de `tiempos_seg`. Es la parte 'cara' por agente de la simulación
    detallada: no depende del resto de los agentes, por eso se puede repartir
    en chunks entre procesos (paralelismo de datos, nivel 2)."""
    n_agentes = len(agentes)
    n_pasos = len(tiempos_seg)
    out = np.empty((n_agentes, n_pasos, 2), dtype=np.float64)

    nodos = agentes["nodo_origen"].to_numpy()
    velocidades = agentes["velocidad_mps"].to_numpy()
    t_reaccion_seg = agentes["t_reaccion_min"].to_numpy() * 60.0

    for i in range(n_agentes):
        ruta = rutas.get(nodos[i], [nodos[i]])
        for j, t in enumerate(tiempos_seg):
            dist = max(0.0, t - t_reaccion_seg[i]) * velocidades[i]
            out[i, j] = _posicion_en_ruta(G, ruta, dist)
    return out
