package tsunami;

import java.util.SplittableRandom;

/** Lógica de un escenario Monte Carlo: versión rápida (multi-fuente) y naive (por agente). */
public final class Simulacion {
    private Simulacion() {}

    public static final double TIEMPO_TSUNAMI_MIN_DEFAULT = 20.0;
    public static final double GRID_SIZE_M_DEFAULT = 150.0;

    private static final double RANGO_REACCION_MIN = 2.0, RANGO_REACCION_MAX = 8.0;
    private static final double RANGO_MOVREDUCIDA_MIN = 0.05, RANGO_MOVREDUCIDA_MAX = 0.25;
    private static final double RANGO_BLOQUEO_MIN = 0.0, RANGO_BLOQUEO_MAX = 0.08;

    public record Parametros(double reaccionMediaMin, double pctMovilidadReducida, double pctBloqueo, boolean dia) {}

    private static Parametros parametrosEscenario(SplittableRandom rng) {
        double reaccionMedia = rng.nextDouble(RANGO_REACCION_MIN, RANGO_REACCION_MAX);
        double pctMov = rng.nextDouble(RANGO_MOVREDUCIDA_MIN, RANGO_MOVREDUCIDA_MAX);
        double pctBloqueo = rng.nextDouble(RANGO_BLOQUEO_MIN, RANGO_BLOQUEO_MAX);
        boolean dia = rng.nextDouble() < 0.5;
        return new Parametros(reaccionMedia, pctMov, pctBloqueo, dia);
    }

    /** Selección sin reemplazo de {@code pctBloqueo * m} aristas (Fisher-Yates parcial). */
    private static boolean[] callesBloqueadas(Grafo g, double pctBloqueo, SplittableRandom rng) {
        boolean[] bloq = new boolean[g.m];
        int nBloq = (int) (g.m * pctBloqueo);
        if (nBloq <= 0) return bloq;
        int[] indices = new int[g.m];
        for (int i = 0; i < g.m; i++) indices[i] = i;
        for (int i = 0; i < nBloq; i++) {
            int j = i + rng.nextInt(g.m - i);
            int tmp = indices[i];
            indices[i] = indices[j];
            indices[j] = tmp;
            bloq[indices[i]] = true;
        }
        return bloq;
    }

    private static long celdaGrid(Grafo g, int nodo, double gridSizeM) {
        double mPorGradoLat = 111_320.0;
        double mPorGradoLon = 111_320.0 * Math.cos(Math.toRadians(Agentes.CENTRO_LAT));
        double x = (g.lon[nodo] - Agentes.CENTRO_LON) * mPorGradoLon;
        double y = (g.lat[nodo] - Agentes.CENTRO_LAT) * mPorGradoLat;
        int cx = (int) Math.floor(x / gridSizeM);
        int cy = (int) Math.floor(y / gridSizeM);
        return ((long) cx << 32) | (cy & 0xFFFFFFFFL);
    }

    public static int celdaX(long celda) { return (int) (celda >> 32); }
    public static int celdaY(long celda) { return (int) (celda & 0xFFFFFFFFL); }

    /**
     * Corre un escenario completo (sortea sus parámetros, calcula la
     * distancia de cada nodo a la zona segura con UN solo Dijkstra
     * multi-fuente, genera agentes y determina si cada uno alcanza o no la
     * zona segura a tiempo) y acumula el resultado en {@code acc}.
     */
    public static void simularEscenarioRapido(Grafo g, long seed, int nAgentes,
                                               double tiempoTsunamiMin, Acumulador acc) {
        SplittableRandom rng = new SplittableRandom(seed);
        Parametros p = parametrosEscenario(rng);
        boolean[] bloqueadas = callesBloqueadas(g, p.pctBloqueo(), rng);
        double[] dist = g.distanciasZonaSegura(bloqueadas);

        int[] candidatos = Agentes.nodosEnRiesgo(g);
        Agentes.Agente[] agentes = Agentes.generar(g, nAgentes, rng, p.pctMovilidadReducida(),
                p.dia(), p.reaccionMediaMin(), candidatos);

        for (Agentes.Agente a : agentes) {
            double d = dist[a.nodoOrigen()];
            double tiempoViajeMin = (d / a.velocidadMps()) / 60.0;
            double tiempoLlegada = a.tReaccionMin() + tiempoViajeMin;
            boolean noAlcanzo = !Double.isFinite(tiempoLlegada) || tiempoLlegada > tiempoTsunamiMin;

            acc.nAgentesTotal++;
            if (noAlcanzo) {
                acc.nNoAlcanzoTotal++;
            } else {
                int bin = (int) Math.min(acc.histBins.length - 1, Math.floor(tiempoLlegada));
                acc.histBins[bin]++;
            }

            long celda = celdaGrid(g, a.nodoOrigen(), GRID_SIZE_M_DEFAULT);
            long[] cell = acc.grid.computeIfAbsent(celda, k -> new long[2]);
            cell[0]++;
            if (noAlcanzo) cell[1]++;
        }
    }

    /**
     * Variante de referencia: un Dijkstra POR AGENTE (sin el truco
     * multi-fuente), solo para comparar el costo contra
     * {@link #simularEscenarioRapido}. Devuelve [nAgentes, nNoAlcanzo].
     */
    public static long[] simularEscenarioNaive(Grafo g, long seed, int nAgentes, double tiempoTsunamiMin) {
        SplittableRandom rng = new SplittableRandom(seed);
        Parametros p = parametrosEscenario(rng);
        boolean[] bloqueadas = callesBloqueadas(g, p.pctBloqueo(), rng);

        int[] candidatos = Agentes.nodosEnRiesgo(g);
        Agentes.Agente[] agentes = Agentes.generar(g, nAgentes, rng, p.pctMovilidadReducida(),
                p.dia(), p.reaccionMediaMin(), candidatos);

        long noAlcanzo = 0;
        for (Agentes.Agente a : agentes) {
            double d = g.distanciaIngenuaHastaSegura(a.nodoOrigen(), bloqueadas);
            double tiempoViajeMin = (d / a.velocidadMps()) / 60.0;
            double tiempoLlegada = a.tReaccionMin() + tiempoViajeMin;
            if (!Double.isFinite(tiempoLlegada) || tiempoLlegada > tiempoTsunamiMin) noAlcanzo++;
        }
        return new long[]{nAgentes, noAlcanzo};
    }
}
