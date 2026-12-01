"""Demo de punta a punta (< 5 minutos): carga datos, corre la simulación
Monte Carlo en secuencial y en paralelo, compara tiempos y genera las
visualizaciones principales.

Uso:
    python main.py
"""
from __future__ import annotations

import os
import time
from pathlib import Path

from src.grafo import DATA_DIR_DEFAULT, cargar_datos
from src.paralelo import ejecutar_monte_carlo_paralelo, ejecutar_monte_carlo_secuencial
from src.simulacion import TIEMPO_TSUNAMI_MIN_DEFAULT
from src.visualizacion import histograma_tiempos, mapa_calor

N_ESCENARIOS_DEMO = 2000
N_AGENTES_DEMO = 5000
MASTER_SEED_DEMO = 42


def main():
    t_inicio = time.perf_counter()
    data_dir = Path(DATA_DIR_DEFAULT)
    graphml_path = data_dir / "iquique.graphml"

    if not graphml_path.exists() or not (data_dir / "grafo_simple.pkl").exists():
        raise SystemExit(
            "Faltan datos en data/. Corre primero (una vez, con internet):\n"
            "    python -m src.grafo"
        )

    print("=" * 70)
    print("Simulación de evacuación por tsunami — Iquique")
    print("=" * 70)

    print("\nCargando grafo y elevaciones (offline)...")
    G, G_osmnx, elevaciones, nodos_seguros = cargar_datos(data_dir)
    print(
        f"  {len(G.nodes)} nodos, {len(G.edges)} aristas, "
        f"zona segura: {len(nodos_seguros)} nodos (cota >= 30 m)"
    )

    print(f"\n[1/3] Simulación SECUENCIAL ({N_ESCENARIOS_DEMO} escenarios x {N_AGENTES_DEMO} agentes)...")
    t0 = time.perf_counter()
    res_sec = ejecutar_monte_carlo_secuencial(
        G, nodos_seguros, N_ESCENARIOS_DEMO, N_AGENTES_DEMO, MASTER_SEED_DEMO, TIEMPO_TSUNAMI_MIN_DEFAULT,
        mostrar_progreso=True,
    )
    t_sec = time.perf_counter() - t0
    print(f"  tiempo secuencial: {t_sec:.2f} s  |  % no alcanzó zona segura: {res_sec['pct_no_alcanzo']:.1%}")

    n_procesos = min(os.cpu_count() or 4, 8)
    print(f"\n[2/3] Misma simulación en PARALELO con {n_procesos} procesos...")
    t0 = time.perf_counter()
    res_par = ejecutar_monte_carlo_paralelo(
        data_dir, elevaciones, N_ESCENARIOS_DEMO, N_AGENTES_DEMO,
        n_procesos, MASTER_SEED_DEMO, TIEMPO_TSUNAMI_MIN_DEFAULT,
        mostrar_progreso=True,
    )
    t_par = time.perf_counter() - t0
    speedup = t_sec / t_par if t_par > 0 else float("nan")
    eficiencia = speedup / n_procesos
    print(f"  tiempo paralelo:   {t_par:.2f} s  |  speedup: {speedup:.2f}x  |  eficiencia: {eficiencia:.2f}")

    iguales = res_sec["n_no_alcanzo_total"] == res_par["n_no_alcanzo_total"]
    print(f"  resultado idéntico secuencial vs paralelo (misma semilla maestra): {iguales}")

    print("\n  Procesos | Tiempo (s) | Speedup | Eficiencia")
    print(f"  {1:>8} | {t_sec:>10.2f} | {1.00:>7.2f} | {1.00:>10.2f}")
    print(f"  {n_procesos:>8} | {t_par:>10.2f} | {speedup:>7.2f} | {eficiencia:>10.2f}")

    print("\n[3/3] Generando visualizaciones (mapa de calor + histograma)...")
    p1 = mapa_calor(res_par, G_osmnx=G_osmnx)
    p2 = histograma_tiempos(res_par)
    print(f"  mapa de calor: {p1}")
    print(f"  histograma:    {p2}")

    print(f"\nListo. Tiempo total de la demo: {time.perf_counter() - t_inicio:.1f} s")
    print("Tabla completa 1/2/4/8 procesos + gráficos de speedup/eficiencia: python -m src.benchmark")


if __name__ == "__main__":
    main()
