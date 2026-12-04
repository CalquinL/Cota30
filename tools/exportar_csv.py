"""Exporta los datos ya descargados (data/iquique.graphml + elevaciones.npy)
a un formato simple que la versión Java puede leer sin ninguna dependencia:

    data/nodos.csv        id,lat,lon
    data/aristas.csv       u,v,length_m
    data/elevaciones.bin   doubles little-endian, 1 por nodo, mismo orden que nodos.csv

No vuelve a golpear OpenStreetMap ni OpenTopoData: reusa `src.grafo.cargar_datos()`
sobre los archivos ya cacheados.

Uso:
    python -m tools.exportar_csv
"""
from __future__ import annotations

import struct
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from src.grafo import DATA_DIR_DEFAULT, cargar_datos


def exportar(data_dir: Path = DATA_DIR_DEFAULT) -> None:
    data_dir = Path(data_dir)
    print("Cargando datos ya descargados (offline)...")
    G, G_osmnx, elevaciones, nodos_seguros = cargar_datos(data_dir)

    orden = list(G.nodes())
    print(f"  {len(orden)} nodos, {G.number_of_edges()} aristas")

    with open(data_dir / "nodos.csv", "w", encoding="utf-8") as f:
        f.write("id,lat,lon\n")
        for n in orden:
            d = G.nodes[n]
            f.write(f"{n},{d['y']},{d['x']}\n")

    with open(data_dir / "aristas.csv", "w", encoding="utf-8") as f:
        f.write("u,v,length_m\n")
        for u, v, data in G.edges(data=True):
            f.write(f"{u},{v},{data['length']}\n")

    with open(data_dir / "elevaciones.bin", "wb") as f:
        for n in orden:
            f.write(struct.pack("<d", float(elevaciones[n])))

    print(f"Listo: nodos.csv, aristas.csv, elevaciones.bin en {data_dir}")


if __name__ == "__main__":
    exportar()
