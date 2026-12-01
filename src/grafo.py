"""
Descarga/carga del grafo peatonal de una ciudad costera (por defecto Iquique),
obtiene elevaciones y calcula la zona segura (cota >= 30 m).

Uso (una sola vez, requiere internet):
    python -m src.grafo

Después de eso, el resto del proyecto trabaja 100% offline con los archivos
guardados en data/.
"""
from __future__ import annotations

import json
import os
import pickle
import time
from pathlib import Path

import networkx as nx
import numpy as np
import requests

PLACE_DEFAULT = "Iquique, Tarapacá, Chile"
COTA_SEGURA_M = 30.0
DATA_DIR_DEFAULT = Path(__file__).resolve().parent.parent / "data"

# Punto de referencia aproximado del centro cívico (Plaza Prat, Iquique).
CENTRO_CIVICO = (-20.2133, -70.1503)  # (lat, lon)


def descargar_grafo(place: str = PLACE_DEFAULT):
    """Descarga el grafo peatonal de OpenStreetMap para `place`."""
    import osmnx as ox

    ox.settings.use_cache = True
    ox.settings.log_console = False
    G = ox.graph_from_place(place, network_type="walk", simplify=True)
    # osmnx ya añade 'length' (metros, geodésico) a cada arista al construir el grafo.
    return G


def obtener_elevaciones(
    G,
    dataset: str = "srtm90m",
    batch_size: int = 100,
    pausa: float = 1.1,
    reintentos: int = 3,
) -> dict:
    """Obtiene elevaciones (m) por nodo vía la API pública de OpenTopoData.

    Respeta el rate limit (~1 req/s) de la API pública. Si la API no responde
    tras los reintentos, cae a un modelo sintético basado en distancia a la
    costa para que el pipeline nunca se detenga por falta de conectividad.
    """
    nodes = list(G.nodes)
    elevaciones: dict = {}

    try:
        for i in range(0, len(nodes), batch_size):
            batch = nodes[i : i + batch_size]
            locs = "|".join(f"{G.nodes[n]['y']},{G.nodes[n]['x']}" for n in batch)
            url = f"https://api.opentopodata.org/v1/{dataset}?locations={locs}"

            data = None
            for intento in range(reintentos):
                resp = requests.get(url, timeout=30)
                if resp.status_code == 200:
                    data = resp.json()
                    break
                time.sleep(pausa * (intento + 1))
            if data is None:
                raise RuntimeError(f"OpenTopoData no respondió para el lote {i}")

            for n, r in zip(batch, data["results"]):
                elev = r.get("elevation")
                elevaciones[n] = float(elev) if elev is not None else 0.0

            print(f"  elevaciones: {min(i + batch_size, len(nodes))}/{len(nodes)}")
            time.sleep(pausa)

        return elevaciones

    except Exception as exc:  # noqa: BLE001 - fallback intencional y amplio
        print(f"Aviso: falló la consulta a OpenTopoData ({exc}).")
        print("Usando modelo sintético de elevación (gradiente por distancia a la costa).")
        return _elevacion_sintetica(G)


def _elevacion_sintetica(G) -> dict:
    """Fallback sin internet: aproxima la elevación con un gradiente lineal
    desde la línea de costa (longitud mínima observada) hacia el interior,
    más algo de ruido. Es solo un respaldo de robustez, no una fuente real."""
    lons = np.array([G.nodes[n]["x"] for n in G.nodes])
    lon_costa = lons.min()
    rng = np.random.default_rng(0)
    elevaciones = {}
    for n in G.nodes:
        dist_grados = G.nodes[n]["x"] - lon_costa
        base = max(0.0, dist_grados * 9000.0)  # ~9 km por grado de longitud a esta latitud
        ruido = rng.normal(0, 3)
        elevaciones[n] = max(0.0, base + ruido)
    return elevaciones


def a_grafo_simple(G_osmnx) -> nx.Graph:
    """Convierte el MultiDiGraph de osmnx a un Graph simple no dirigido,
    quedándose con la arista más corta entre cada par de nodos."""
    H = nx.Graph()
    H.add_nodes_from((n, dict(data)) for n, data in G_osmnx.nodes(data=True))
    for u, v, data in G_osmnx.edges(data=True):
        length = float(data.get("length", 1.0))
        if H.has_edge(u, v):
            if length < H[u][v]["length"]:
                H[u][v]["length"] = length
        else:
            H.add_edge(u, v, length=length)
    return H


def construir_y_guardar(place: str = PLACE_DEFAULT, out_dir: Path = DATA_DIR_DEFAULT):
    import osmnx as ox

    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    print(f"Descargando grafo peatonal de: {place}")
    G = descargar_grafo(place)
    print(f"Grafo descargado: {len(G.nodes)} nodos, {len(G.edges)} aristas")

    print("Obteniendo elevaciones (OpenTopoData, puede tardar algunos minutos)...")
    elevaciones = obtener_elevaciones(G)

    ox.save_graphml(G, out_dir / "iquique.graphml")

    ids = np.array(list(G.nodes), dtype=np.int64)
    elev_arr = np.array([elevaciones[n] for n in G.nodes], dtype=np.float64)
    np.save(out_dir / "nodos_ids.npy", ids)
    np.save(out_dir / "elevaciones.npy", elev_arr)

    # Versión liviana del grafo (nx.Graph simple + 'elev' por nodo) en pickle:
    # cargarla no requiere importar osmnx (~4-5 s solo en el import), así que
    # es la que usan los workers de multiprocessing para no pagar ese costo
    # en cada proceso (ver src/paralelo.py).
    G_simple = a_grafo_simple(G)
    nx.set_node_attributes(G_simple, elevaciones, "elev")
    with open(out_dir / "grafo_simple.pkl", "wb") as f:
        pickle.dump(G_simple, f, protocol=pickle.HIGHEST_PROTOCOL)

    n_seguros = int((elev_arr >= COTA_SEGURA_M).sum())
    meta = {
        "place": place,
        "n_nodos": len(G.nodes),
        "n_aristas": len(G.edges),
        "n_nodos_seguros": n_seguros,
        "cota_segura_m": COTA_SEGURA_M,
    }
    with open(out_dir / "meta.json", "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)

    print(f"Listo. Nodos sobre cota {COTA_SEGURA_M} m (zona segura): {n_seguros}")
    print(f"Datos guardados en: {out_dir}")
    return meta


def cargar_grafo_simple(data_dir: Path = DATA_DIR_DEFAULT) -> nx.Graph:
    """Carga el grafo simple (pickle) para cálculo puro. A diferencia de
    `cargar_datos`, NO importa osmnx (ese import por sí solo toma varios
    segundos): esto es lo que usan los workers de multiprocessing en su
    `initializer`, una sola vez por proceso, no por tarea."""
    with open(Path(data_dir) / "grafo_simple.pkl", "rb") as f:
        return pickle.load(f)


def cargar_datos(data_dir: Path = DATA_DIR_DEFAULT):
    """Carga grafo + elevaciones desde disco (offline).

    Devuelve:
        G: nx.Graph simple no dirigido con atributo 'length' por arista y
           'x','y','elev' por nodo, listo para Dijkstra.
        G_osmnx: grafo original de osmnx (para graficar con osmnx.plot_graph).
        elevaciones: dict {nodo: elevacion_m}
        nodos_seguros: set de nodos con elevacion >= COTA_SEGURA_M
    """
    import osmnx as ox

    data_dir = Path(data_dir)
    G_osmnx = ox.load_graphml(data_dir / "iquique.graphml")
    G_osmnx = nx.relabel_nodes(G_osmnx, {n: int(n) for n in G_osmnx.nodes})

    G = cargar_grafo_simple(data_dir)
    elevaciones = nx.get_node_attributes(G, "elev")

    nodos_seguros = {n for n, e in elevaciones.items() if e >= COTA_SEGURA_M and n in G.nodes}
    return G, G_osmnx, elevaciones, nodos_seguros


_SUPER = "__SAFE__"


def _grafo_con_super_fuente(G: nx.Graph, nodos_seguros: set, aristas_bloqueadas=None):
    """Prepara (in place si no hay bloqueos, o sobre una copia si los hay) un
    grafo con un nodo virtual conectado a costo 0 a todos los nodos seguros,
    para resolver la distancia/ruta a la zona segura con un solo Dijkstra
    multi-fuente en vez de uno por agente. Devuelve (H, limpiar) donde
    `limpiar` indica si hay que remover el nodo virtual de H al terminar."""
    if aristas_bloqueadas:
        H = G.copy()
        H.remove_edges_from(aristas_bloqueadas)
        limpiar = False  # H es una copia descartable
    else:
        H = G
        limpiar = True  # H es el grafo compartido: hay que dejarlo como estaba

    if H.has_node(_SUPER):
        H.remove_node(_SUPER)
    H.add_node(_SUPER)
    for s in nodos_seguros:
        if H.has_node(s) and s != _SUPER:
            H.add_edge(_SUPER, s, length=0.0)
    return H, limpiar


def distancias_a_zona_segura(G: nx.Graph, nodos_seguros: set, aristas_bloqueadas=None) -> dict:
    """Dijkstra multi-fuente: distancia mínima (m) de cada nodo a la zona
    segura, calculada una sola vez por escenario (no una vez por agente)."""
    H, limpiar = _grafo_con_super_fuente(G, nodos_seguros, aristas_bloqueadas)
    dist = nx.single_source_dijkstra_path_length(H, _SUPER, weight="length")
    if limpiar:
        H.remove_node(_SUPER)
    dist.pop(_SUPER, None)
    inf = float("inf")
    return {n: dist.get(n, inf) for n in G.nodes}


def rutas_a_zona_segura(G: nx.Graph, nodos_seguros: set, aristas_bloqueadas=None):
    """Igual que `distancias_a_zona_segura` pero además devuelve, para cada
    nodo, la ruta (lista de nodos) hasta el nodo seguro más cercano. Se usa
    solo para la simulación detallada/animación (más cara que la rápida)."""
    H, limpiar = _grafo_con_super_fuente(G, nodos_seguros, aristas_bloqueadas)
    dist, paths = nx.single_source_dijkstra(H, _SUPER, weight="length")
    if limpiar:
        H.remove_node(_SUPER)
    dist.pop(_SUPER, None)
    inf = float("inf")
    dist_full = {n: dist.get(n, inf) for n in G.nodes}
    rutas = {n: list(reversed(p))[:-1] for n, p in paths.items() if n != _SUPER}
    return dist_full, rutas


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--place", default=PLACE_DEFAULT)
    parser.add_argument("--out-dir", default=str(DATA_DIR_DEFAULT))
    args = parser.parse_args()

    construir_y_guardar(args.place, Path(args.out_dir))
