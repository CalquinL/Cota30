package tsunami;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mide tiempo, speedup y eficiencia con 1, 2, 4 y 8 procesos (tabla y
 * gráficos de la sección 8 de CLAUDE.md), además de escalabilidad por
 * cantidad de agentes y la comparación Dijkstra ingenuo vs. optimizado.
 *
 * Uso:
 *   java -cp out tsunami.Benchmark [dataDir] [nEscenarios] [nAgentes]
 */
public final class Benchmark {

    public record Fila(int procesos, double tiempoS, double speedup, double eficiencia, double pctNoAlcanzo) {}

    public static List<Fila> correr(Grafo g, Path dataDir, int nEscenarios, int nAgentes,
                                     int[] procesos, long masterSeed, double tiempoTsunamiMin) throws IOException {
        int cores = Runtime.getRuntime().availableProcessors();
        List<Fila> filas = new ArrayList<>();
        double t1 = -1;
        for (int p : procesos) {
            if (p > cores) continue;
            long t0 = System.nanoTime();
            Acumulador acc = (p == 1)
                    ? Secuencial.ejecutar(g, nEscenarios, nAgentes, masterSeed, tiempoTsunamiMin)
                    : Coordinador.ejecutar(dataDir, nEscenarios, nAgentes, p, masterSeed, tiempoTsunamiMin);
            double t = (System.nanoTime() - t0) / 1e9;
            if (p == 1) t1 = t;
            double speedup = t1 / t;
            double eficiencia = speedup / p;
            filas.add(new Fila(p, t, speedup, eficiencia, acc.pctNoAlcanzo()));
            System.out.printf("  procesos=%2d  tiempo=%7.2fs  speedup=%5.2f  eficiencia=%5.2f%n", p, t, speedup, eficiencia);
        }
        return filas;
    }

    public static void guardarCsv(List<Fila> filas, Path destino) throws IOException {
        destino.getParent().toFile().mkdirs();
        try (PrintWriter w = new PrintWriter(destino.toFile())) {
            w.println("procesos,tiempo_s,speedup,eficiencia,pct_no_alcanzo");
            for (Fila f : filas) {
                w.printf(Locale.ROOT, "%d,%f,%f,%f,%f%n", f.procesos(), f.tiempoS(), f.speedup(), f.eficiencia(), f.pctNoAlcanzo());
            }
        }
    }

    public static List<double[]> escalabilidadPorAgentes(Path dataDir, Grafo g, int nEscenarios,
                                                          int[] nAgentesLista, int nProcesos,
                                                          long masterSeed, double tiempoTsunamiMin) throws IOException {
        List<double[]> filas = new ArrayList<>();
        for (int nAg : nAgentesLista) {
            long t0 = System.nanoTime();
            Coordinador.ejecutar(dataDir, nEscenarios, nAg, nProcesos, masterSeed, tiempoTsunamiMin);
            double t = (System.nanoTime() - t0) / 1e9;
            filas.add(new double[]{nAg, t});
            System.out.printf("  n_agentes=%6d  tiempo=%7.2fs%n", nAg, t);
        }
        return filas;
    }

    public static List<double[]> compararNaiveVsOptimizado(Grafo g, int[] nAgentesLista, long seed, double tiempoTsunamiMin) {
        // Calentamiento de la JIT antes de medir (si no, la primera corrida
        // sale artificialmente lenta y distorsiona la comparación).
        Simulacion.simularEscenarioRapido(g, seed, 50, tiempoTsunamiMin, new Acumulador(tiempoTsunamiMin));
        Simulacion.simularEscenarioNaive(g, seed, 50, tiempoTsunamiMin);

        List<double[]> filas = new ArrayList<>();
        for (int nAg : nAgentesLista) {
            long t0 = System.nanoTime();
            Acumulador acc = new Acumulador(tiempoTsunamiMin);
            Simulacion.simularEscenarioRapido(g, seed, nAg, tiempoTsunamiMin, acc);
            double tOpt = (System.nanoTime() - t0) / 1e9;

            t0 = System.nanoTime();
            Simulacion.simularEscenarioNaive(g, seed, nAg, tiempoTsunamiMin);
            double tNaive = (System.nanoTime() - t0) / 1e9;

            filas.add(new double[]{nAg, tOpt, tNaive});
            System.out.printf("  n_agentes=%4d  optimizado=%8.4fs  naive=%10.4fs%n", nAg, tOpt, tNaive);
        }
        return filas;
    }

    public static void main(String[] args) throws Exception {
        Path dataDir = Path.of(args.length > 0 ? args[0] : "../data");
        int nEscenarios = Integer.parseInt(args.length > 1 ? args[1] : "60000");
        int nAgentes = Integer.parseInt(args.length > 2 ? args[2] : "5000");
        long masterSeed = 42L;
        double tiempoTsunami = Simulacion.TIEMPO_TSUNAMI_MIN_DEFAULT;

        System.out.println("Cargando grafo...");
        Grafo g = Grafo.cargar(dataDir);
        System.out.printf("  %d nodos, %d aristas, %d núcleos disponibles%n",
                g.n, g.m, Runtime.getRuntime().availableProcessors());

        System.out.println("\n== Benchmark: tiempo/speedup/eficiencia vs. número de procesos ==");
        List<Fila> filas = correr(g, dataDir, nEscenarios, nAgentes, new int[]{1, 2, 4, 8}, masterSeed, tiempoTsunami);
        guardarCsv(filas, dataDir.resolve("benchmark_java.csv"));

        double[] procesosArr = filas.stream().mapToDouble(Fila::procesos).toArray();
        double[] speedupArr = filas.stream().mapToDouble(Fila::speedup).toArray();
        double[] eficienciaArr = filas.stream().mapToDouble(Fila::eficiencia).toArray();
        Visualizacion.graficoSpeedup(procesosArr, speedupArr, dataDir.resolve("speedup_java.png"));
        Visualizacion.graficoEficiencia(procesosArr, eficienciaArr, dataDir.resolve("eficiencia_java.png"));

        System.out.println("\n== Escalabilidad: tiempo vs. cantidad de agentes ==");
        int nProcesosEscala = Math.min(8, Runtime.getRuntime().availableProcessors());
        List<double[]> escala = escalabilidadPorAgentes(dataDir, g, Math.max(2000, nEscenarios / 4),
                new int[]{500, 1000, 2000, 4000, 8000}, nProcesosEscala, masterSeed, tiempoTsunami);
        try (PrintWriter w = new PrintWriter(dataDir.resolve("escalabilidad_java.csv").toFile())) {
            w.println("n_agentes,tiempo_s");
            for (double[] f : escala) w.printf(Locale.ROOT, "%d,%f%n", (int) f[0], f[1]);
        }
        Visualizacion.graficoEscalabilidad(
                escala.stream().mapToDouble(f -> f[0]).toArray(),
                escala.stream().mapToDouble(f -> f[1]).toArray(),
                dataDir.resolve("escalabilidad_java.png"));

        System.out.println("\n== Dijkstra ingenuo (por agente) vs. optimizado (multi-fuente) ==");
        List<double[]> naive = compararNaiveVsOptimizado(g, new int[]{10, 50, 200, 1000, 5000}, 1L, tiempoTsunami);
        try (PrintWriter w = new PrintWriter(dataDir.resolve("naive_vs_optimizado_java.csv").toFile())) {
            w.println("n_agentes,t_optimizado_s,t_naive_s");
            for (double[] f : naive) w.printf(Locale.ROOT, "%d,%f,%f%n", (int) f[0], f[1], f[2]);
        }

        System.out.println("\nListo. Resultados y gráficos guardados en: " + dataDir);
    }
}
