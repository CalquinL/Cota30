"""Visualización de resultados: mapa de calor, histograma y animación."""
from __future__ import annotations

import math
from pathlib import Path

import numpy as np

from .grafo import CENTRO_CIVICO, DATA_DIR_DEFAULT
from .simulacion import GRID_SIZE_M_DEFAULT


def _celda_a_latlon(celda: tuple, grid_size_m: float) -> tuple:
    lat0, lon0 = CENTRO_CIVICO
    m_por_grado_lat = 111_320.0
    m_por_grado_lon = 111_320.0 * math.cos(math.radians(lat0))
    cx, cy = celda
    x_m = (cx + 0.5) * grid_size_m
    y_m = (cy + 0.5) * grid_size_m
    return lat0 + y_m / m_por_grado_lat, lon0 + x_m / m_por_grado_lon


def _dibujar_fondo(ax, G_osmnx=None, G=None):
    if G_osmnx is not None:
        import osmnx as ox

        ox.plot_graph(
            G_osmnx, ax=ax, show=False, close=False, node_size=0,
            edge_color="#cccccc", edge_linewidth=0.5,
        )
    elif G is not None:
        for u, v in G.edges():
            ax.plot(
                [G.nodes[u]["x"], G.nodes[v]["x"]],
                [G.nodes[u]["y"], G.nodes[v]["y"]],
                color="#cccccc", linewidth=0.5, zorder=1,
            )


def mapa_calor(
    resultado_agregado: dict,
    out_path=None,
    G_osmnx=None,
    G=None,
    grid_size_m: float = GRID_SIZE_M_DEFAULT,
    min_agentes_celda: int = 3,
):
    """Mapa de calor: probabilidad de NO alcanzar zona segura por celda."""
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    out_path = Path(out_path) if out_path else DATA_DIR_DEFAULT / "mapa_calor.png"

    fig, ax = plt.subplots(figsize=(8, 8))
    _dibujar_fondo(ax, G_osmnx, G)

    lats, lons, probs, tams = [], [], [], []
    for celda, (tot, fallo) in resultado_agregado["grid"].items():
        if tot < min_agentes_celda:
            continue
        lat, lon = _celda_a_latlon(celda, grid_size_m)
        lats.append(lat)
        lons.append(lon)
        probs.append(fallo / tot)
        tams.append(min(120, 15 + tot / 5))

    sc = ax.scatter(lons, lats, c=probs, s=tams, cmap="Reds", vmin=0, vmax=1, zorder=3, edgecolor="k", linewidth=0.2)
    plt.colorbar(sc, ax=ax, label="Probabilidad de no alcanzar zona segura")
    ax.set_title("Mapa de riesgo de evacuación por sector")
    ax.set_xlabel("Longitud")
    ax.set_ylabel("Latitud")
    fig.savefig(out_path, dpi=150, bbox_inches="tight")
    plt.close(fig)
    return out_path


def mapa_calor_interactivo(resultado_agregado: dict, out_path=None, grid_size_m: float = GRID_SIZE_M_DEFAULT, min_agentes_celda: int = 3):
    """Versión interactiva (folium) del mapa de calor, opcional."""
    import folium

    out_path = Path(out_path) if out_path else DATA_DIR_DEFAULT / "mapa_calor.html"
    m = folium.Map(location=list(CENTRO_CIVICO), zoom_start=14, tiles="cartodbpositron")

    for celda, (tot, fallo) in resultado_agregado["grid"].items():
        if tot < min_agentes_celda:
            continue
        lat, lon = _celda_a_latlon(celda, grid_size_m)
        prob = fallo / tot
        folium.CircleMarker(
            location=(lat, lon),
            radius=4 + min(10, tot / 10),
            color=None,
            fill=True,
            fill_color=f"#{int(255 * prob):02x}{int(255 * (1 - prob)):02x}00",
            fill_opacity=0.7,
            popup=f"agentes={tot}, no alcanzó={fallo} ({prob:.0%})",
        ).add_to(m)

    m.save(str(out_path))
    return out_path


def histograma_tiempos(resultado_agregado: dict, out_path=None):
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    out_path = Path(out_path) if out_path else DATA_DIR_DEFAULT / "histograma_tiempos.png"
    tiempos = resultado_agregado["tiempos_llegada_min"]

    fig, ax = plt.subplots(figsize=(7, 4.5))
    ax.hist(tiempos, bins=30, color="steelblue", edgecolor="white")
    ax.set_xlabel("Tiempo de evacuación (min)")
    ax.set_ylabel("Cantidad de agentes")
    ax.set_title("Distribución de tiempos de evacuación (agentes que alcanzaron zona segura)")
    fig.savefig(out_path, dpi=150, bbox_inches="tight")
    plt.close(fig)
    return out_path


def animar_escenario(resultado_detallado: dict, out_path=None, G_osmnx=None, G=None, fps: int = 10):
    """Animación de la evacuación de un escenario detallado (trayectorias
    paso a paso, ver src/simulacion.py: simular_escenario_detallado)."""
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    from matplotlib.animation import FuncAnimation, PillowWriter

    out_path = Path(out_path) if out_path else DATA_DIR_DEFAULT / "animacion.gif"
    trayectorias = resultado_detallado["trayectorias"]  # (n_agentes, n_pasos, 2) -> (lon, lat)
    tiempos_seg = resultado_detallado["tiempos_seg"]

    fig, ax = plt.subplots(figsize=(7, 7))
    _dibujar_fondo(ax, G_osmnx, G)

    scat = ax.scatter(trayectorias[:, 0, 0], trayectorias[:, 0, 1], s=10, c="crimson", zorder=3)
    titulo = ax.set_title("t = 0.0 min")

    def update(frame):
        scat.set_offsets(trayectorias[:, frame, :])
        titulo.set_text(f"t = {tiempos_seg[frame] / 60:.1f} min")
        return scat, titulo

    anim = FuncAnimation(fig, update, frames=trayectorias.shape[1], interval=1000 / fps)
    anim.save(str(out_path), writer=PillowWriter(fps=fps))
    plt.close(fig)
    return out_path
