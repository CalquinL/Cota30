"""Mide tiempo, speedup y eficiencia de la simulación Monte Carlo con
1, 2, 4 y 8 procesos (tabla y gráficos de la sección 8 de CLAUDE.md).

Uso:
    python -m src.benchmark
"""
from __future__ import annotations

import os
import time
from pathlib import Path

import numpy as np
import pandas as pd

from .grafo import DATA_DIR_DEFAULT, cargar_datos
from .paralelo import ejecutar_monte_carlo_paralelo, ejecutar_monte_carlo_secuencial
from .simulacion import (
    TIEMPO_TSUNAMI_MIN_DEFAULT,
    simular_escenario_rapido,
    simular_escenario_secuencial_naive,
)


def correr_benchmark(
    G,
    nodos_seguros,
    data_dir,
    elevaciones: dict,
    n_escenarios: int = 1500,
    n_agentes: int = 5000,
    procesos=(1, 2, 4, 8),
    master_seed: int = 0,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
) -> pd.DataFrame:
    """Corre la misma carga de trabajo (mismos escenarios, misma semilla)
    con distinto número de procesos y mide tiempo/speedup/eficiencia."""
    cpus = os.cpu_count() or 1
    procesos = [p for p in procesos if p <= cpus]

    filas = []
    t1 = None
    for p in procesos:
        t0 = time.perf_counter()
        if p == 1:
            resultado = ejecutar_monte_carlo_secuencial(
                G, nodos_seguros, n_escenarios, n_agentes, master_seed, tiempo_tsunami_min
            )
        else:
            resultado = ejecutar_monte_carlo_paralelo(
                data_dir, elevaciones, n_escenarios, n_agentes, p, master_seed, tiempo_tsunami_min
            )
        t = time.perf_counter() - t0
        if p == 1:
            t1 = t
        speedup = (t1 / t) if t1 else float("nan")
        eficiencia = (speedup / p) if speedup else float("nan")
        filas.append(
            {
                "procesos": p,
                "tiempo_s": t,
                "speedup": speedup,
                "eficiencia": eficiencia,
                "pct_no_alcanzo": resultado["pct_no_alcanzo"],
            }
        )
        print(f"  procesos={p:>2}  tiempo={t:7.2f}s  speedup={speedup:5.2f}  eficiencia={eficiencia:5.2f}")

    return pd.DataFrame(filas)


def graficar_benchmark(df: pd.DataFrame, out_dir: Path = DATA_DIR_DEFAULT):
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)

    fig, ax = plt.subplots()
    ax.plot(df["procesos"], df["speedup"], "o-", label="Speedup real")
    ax.plot(df["procesos"], df["procesos"], "--", color="gray", label="Speedup ideal")
    ax.set_xlabel("Procesos")
    ax.set_ylabel("Speedup")
    ax.set_title("Speedup real vs ideal")
    ax.legend()
    fig.savefig(out_dir / "speedup.png", dpi=150, bbox_inches="tight")
    plt.close(fig)

    fig, ax = plt.subplots()
    ax.plot(df["procesos"], df["eficiencia"], "o-", color="darkorange")
    ax.axhline(1.0, linestyle="--", color="gray")
    ax.set_xlabel("Procesos")
    ax.set_ylabel("Eficiencia (S/p)")
    ax.set_title("Eficiencia vs número de procesos")
    fig.savefig(out_dir / "eficiencia.png", dpi=150, bbox_inches="tight")
    plt.close(fig)


def escalabilidad_por_agentes(
    data_dir,
    elevaciones: dict,
    n_escenarios: int = 40,
    n_agentes_lista=(500, 1000, 2000, 4000, 8000),
    n_procesos: int | None = None,
    master_seed: int = 0,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
) -> pd.DataFrame:
    """Tiempo de la versión paralela al variar la cantidad de agentes por
    escenario (escalabilidad del problema, no del número de procesos)."""
    n_procesos = n_procesos or os.cpu_count()
    filas = []
    for n_ag in n_agentes_lista:
        t0 = time.perf_counter()
        ejecutar_monte_carlo_paralelo(
            data_dir, elevaciones, n_escenarios, n_ag, n_procesos, master_seed, tiempo_tsunami_min
        )
        t = time.perf_counter() - t0
        filas.append({"n_agentes": n_ag, "tiempo_s": t})
        print(f"  n_agentes={n_ag:>6}  tiempo={t:7.2f}s")
    return pd.DataFrame(filas)


def graficar_escalabilidad(df: pd.DataFrame, out_dir: Path = DATA_DIR_DEFAULT):
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    out_dir = Path(out_dir)
    fig, ax = plt.subplots()
    ax.plot(df["n_agentes"], df["tiempo_s"], "o-", color="seagreen")
    ax.set_xlabel("Agentes por escenario")
    ax.set_ylabel("Tiempo (s)")
    ax.set_title("Escalabilidad: tiempo vs cantidad de agentes")
    fig.savefig(out_dir / "escalabilidad.png", dpi=150, bbox_inches="tight")
    plt.close(fig)


def comparar_naive_vs_optimizado(
    G,
    nodos_seguros,
    n_agentes_lista=(10, 30, 60, 100, 200),
    seed: int = 0,
    tiempo_tsunami_min: float = TIEMPO_TSUNAMI_MIN_DEFAULT,
) -> pd.DataFrame:
    """Compara el costo de un Dijkstra por agente (ingenuo) contra el Dijkstra
    multi-fuente una sola vez por escenario (optimizado). Ver sección 4 de
    CLAUDE.md: a mayor cantidad de agentes, mayor la ventaja del optimizado."""
    filas = []
    for n_ag in n_agentes_lista:
        t0 = time.perf_counter()
        simular_escenario_rapido(G, nodos_seguros, seed, n_ag, tiempo_tsunami_min)
        t_opt = time.perf_counter() - t0

        t0 = time.perf_counter()
        simular_escenario_secuencial_naive(G, nodos_seguros, seed, n_ag, tiempo_tsunami_min)
        t_naive = time.perf_counter() - t0

        filas.append({"n_agentes": n_ag, "t_optimizado_s": t_opt, "t_naive_s": t_naive})
        print(f"  n_agentes={n_ag:>4}  optimizado={t_opt:6.3f}s  naive={t_naive:7.3f}s")
    return pd.DataFrame(filas)


if __name__ == "__main__":
    import argparse

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--n-escenarios", type=int, default=1500)
    parser.add_argument("--n-agentes", type=int, default=5000)
    parser.add_argument("--data-dir", default=str(DATA_DIR_DEFAULT))
    args = parser.parse_args()

    data_dir = Path(args.data_dir)

    print("Cargando datos...")
    G, G_osmnx, elevaciones, nodos_seguros = cargar_datos(data_dir)
    print(f"Grafo: {len(G.nodes)} nodos, zona segura: {len(nodos_seguros)} nodos")

    print("\n== Benchmark: tiempo/speedup/eficiencia vs número de procesos ==")
    df_bench = correr_benchmark(
        G, nodos_seguros, data_dir, elevaciones,
        n_escenarios=args.n_escenarios, n_agentes=args.n_agentes,
    )
    df_bench.to_csv(data_dir / "benchmark.csv", index=False)
    graficar_benchmark(df_bench, data_dir)
    print(df_bench.to_string(index=False))

    print("\n== Escalabilidad: tiempo vs cantidad de agentes ==")
    df_escala = escalabilidad_por_agentes(data_dir, elevaciones, n_escenarios=max(20, args.n_escenarios // 4))
    df_escala.to_csv(data_dir / "escalabilidad.csv", index=False)
    graficar_escalabilidad(df_escala, data_dir)

    print("\n== Comparación Dijkstra ingenuo (por agente) vs optimizado (multi-fuente) ==")
    df_naive = comparar_naive_vs_optimizado(G, nodos_seguros)
    df_naive.to_csv(data_dir / "naive_vs_optimizado.csv", index=False)

    print(f"\nListo. Resultados y gráficos guardados en: {data_dir}")
