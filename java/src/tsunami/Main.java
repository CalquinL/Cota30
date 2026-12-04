package tsunami;

import java.nio.file.Path;

/**
 * Demo de punta a punta (< 5 minutos): carga datos, corre la simulación
 * Monte Carlo en secuencial y en paralelo (procesos JVM reales + memoria
 * compartida), compara tiempos y genera las visualizaciones principales.
 *
 * Uso: java -cp out tsunami.Main [dataDir]
 */
public final class Main {
    private static final int N_ESCENARIOS_DEMO = 60_000;
    private static final int N_AGENTES_DEMO = 5_000;
    private static final long MASTER_SEED_DEMO = 42L;

    public static void main(String[] args) throws Exception {
        long tInicio = System.nanoTime();
        Path dataDir = Path.of(args.length > 0 ? args[0] : "../data");

        if (!dataDir.resolve("nodos.csv").toFile().exists()) {
            System.out.println("No se encontró " + dataDir.resolve("nodos.csv") + ".");
            System.out.println("Corre primero (una vez, con los datos ya descargados):");
            System.out.println("    python -m tools.exportar_csv");
            return;
        }

        System.out.println("=".repeat(70));
        System.out.println("Simulación de evacuación por tsunami — Iquique (Java)");
        System.out.println("=".repeat(70));

        System.out.println("\nCargando grafo y elevaciones (offline, memoria compartida)...");
        Grafo g = Grafo.cargar(dataDir);
        int seguros = 0;
        for (int i = 0; i < g.n; i++) if (g.esSeguro(i)) seguros++;
        System.out.printf("  %d nodos, %d aristas, zona segura: %d nodos (cota >= 30 m)%n", g.n, g.m, seguros);

        System.out.printf("%n[1/3] Simulación SECUENCIAL (%d escenarios x %d agentes)...%n", N_ESCENARIOS_DEMO, N_AGENTES_DEMO);
        long t0 = System.nanoTime();
        Acumulador resSec = Secuencial.ejecutar(g, N_ESCENARIOS_DEMO, N_AGENTES_DEMO, MASTER_SEED_DEMO, Simulacion.TIEMPO_TSUNAMI_MIN_DEFAULT);
        double tSec = (System.nanoTime() - t0) / 1e9;
        System.out.printf("  tiempo secuencial: %.2f s  |  %% no alcanzó zona segura: %.1f%%%n", tSec, resSec.pctNoAlcanzo() * 100);

        int nProcesos = Math.min(Runtime.getRuntime().availableProcessors(), 8);
        System.out.printf("%n[2/3] Misma simulación en PARALELO con %d procesos JVM...%n", nProcesos);
        t0 = System.nanoTime();
        Acumulador resPar = Coordinador.ejecutar(dataDir, N_ESCENARIOS_DEMO, N_AGENTES_DEMO, nProcesos, MASTER_SEED_DEMO, Simulacion.TIEMPO_TSUNAMI_MIN_DEFAULT);
        double tPar = (System.nanoTime() - t0) / 1e9;
        double speedup = tSec / tPar;
        double eficiencia = speedup / nProcesos;
        System.out.printf("  tiempo paralelo:   %.2f s  |  speedup: %.2fx  |  eficiencia: %.2f%n", tPar, speedup, eficiencia);

        boolean iguales = resSec.nAgentesTotal == resPar.nAgentesTotal && resSec.nNoAlcanzoTotal == resPar.nNoAlcanzoTotal;
        System.out.println("  resultado idéntico secuencial vs paralelo (misma semilla maestra): " + iguales);

        System.out.println("\n  Procesos | Tiempo (s) | Speedup | Eficiencia");
        System.out.printf("  %8d | %10.2f | %7.2f | %10.2f%n", 1, tSec, 1.00, 1.00);
        System.out.printf("  %8d | %10.2f | %7.2f | %10.2f%n", nProcesos, tPar, speedup, eficiencia);

        System.out.println("\n[3/3] Generando visualizaciones (mapa de calor + histograma)...");
        Visualizacion.mapaCalor(g, resPar, dataDir.resolve("mapa_calor_java.png"), Simulacion.GRID_SIZE_M_DEFAULT, 3);
        Visualizacion.histograma(resPar, dataDir.resolve("histograma_tiempos_java.png"));
        System.out.println("  mapa de calor: " + dataDir.resolve("mapa_calor_java.png"));
        System.out.println("  histograma:    " + dataDir.resolve("histograma_tiempos_java.png"));

        System.out.printf("%nListo. Tiempo total de la demo: %.1f s%n", (System.nanoTime() - tInicio) / 1e9);
        System.out.println("Tabla completa 1/2/4/8 procesos + gráficos: java -cp out tsunami.Benchmark");
    }
}
