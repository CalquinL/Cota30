"""Generación de agentes (personas evacuando) para un escenario."""
from __future__ import annotations

import math

import numpy as np
import pandas as pd

from .grafo import CENTRO_CIVICO, COTA_SEGURA_M


def _distancia_aprox_m(lat1, lon1, lat2, lon2):
    """Distancia aproximada en metros entre dos puntos lat/lon cercanos
    (equirectangular, suficiente para ponderar orígenes dentro de una ciudad)."""
    m_por_grado_lat = 111_320.0
    m_por_grado_lon = 111_320.0 * math.cos(math.radians(lat1))
    dy = (lat1 - lat2) * m_por_grado_lat
    dx = (lon1 - lon2) * m_por_grado_lon
    return math.sqrt(dx * dx + dy * dy)


def nodos_en_riesgo(G) -> list:
    """Nodos bajo la cota segura: población que eventualmente debe evacuar."""
    return [n for n, d in G.nodes(data=True) if d.get("elev", 0.0) < COTA_SEGURA_M]


def _pesos_origen(G, nodos_candidatos: list, hora_dia: str) -> np.ndarray:
    """Pondera los nodos de origen con una gaussiana centrada en el centro
    cívico: de día más concentrada (comercio/trabajo), de noche más dispersa
    hacia zonas residenciales. Es una aproximación: no contamos con datos
    reales de densidad poblacional por manzana."""
    lat0, lon0 = CENTRO_CIVICO
    sigma = 700.0 if hora_dia == "dia" else 2200.0
    dists = np.array(
        [_distancia_aprox_m(G.nodes[n]["y"], G.nodes[n]["x"], lat0, lon0) for n in nodos_candidatos]
    )
    pesos = np.exp(-(dists**2) / (2 * sigma**2)) + 0.05
    return pesos / pesos.sum()


def generar_agentes(
    G,
    n_agentes: int,
    rng: np.random.Generator,
    pct_movilidad_reducida: float = 0.15,
    hora_dia: str = "dia",
    reaccion_media_min: float = 5.0,
    nodos_candidatos: list | None = None,
) -> pd.DataFrame:
    """Genera `n_agentes` con nodo de origen, velocidad y tiempo de reacción."""
    if nodos_candidatos is None:
        nodos_candidatos = nodos_en_riesgo(G)
    pesos = _pesos_origen(G, nodos_candidatos, hora_dia)
    origenes = rng.choice(nodos_candidatos, size=n_agentes, p=pesos)

    movilidad_reducida = rng.random(n_agentes) < pct_movilidad_reducida

    velocidad_normal = np.clip(rng.normal(1.3, 0.25, n_agentes), 0.6, 2.0)
    velocidad_reducida = np.clip(rng.normal(0.6, 0.15, n_agentes), 0.3, 1.0)
    velocidad = np.where(movilidad_reducida, velocidad_reducida, velocidad_normal)

    t_reaccion = np.clip(rng.normal(reaccion_media_min, 2.0, n_agentes), 0.0, 15.0)

    return pd.DataFrame(
        {
            "nodo_origen": origenes,
            "velocidad_mps": velocidad,
            "t_reaccion_min": t_reaccion,
            "movilidad_reducida": movilidad_reducida,
        }
    )
