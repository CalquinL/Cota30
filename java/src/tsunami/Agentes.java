package tsunami;

import java.util.SplittableRandom;

/** Generación de agentes (personas evacuando) para un escenario. */
public final class Agentes {
    private Agentes() {}

    // Punto de referencia aproximado del centro cívico (Plaza Prat, Iquique).
    public static final double CENTRO_LAT = -20.2133;
    public static final double CENTRO_LON = -70.1503;

    public record Agente(int nodoOrigen, double velocidadMps, double tReaccionMin, boolean movilidadReducida) {}

    /** Nodos bajo la cota segura: población que eventualmente debe evacuar. */
    public static int[] nodosEnRiesgo(Grafo g) {
        int c = 0;
        for (int i = 0; i < g.n; i++) if (!g.esSeguro(i)) c++;
        int[] out = new int[c];
        int k = 0;
        for (int i = 0; i < g.n; i++) if (!g.esSeguro(i)) out[k++] = i;
        return out;
    }

    /** Distancia aproximada en metros (equirectangular, suficiente para ponderar orígenes). */
    private static double distanciaAproxM(double lat1, double lon1, double lat2, double lon2) {
        double mPorGradoLat = 111_320.0;
        double mPorGradoLon = 111_320.0 * Math.cos(Math.toRadians(lat1));
        double dy = (lat1 - lat2) * mPorGradoLat;
        double dx = (lon1 - lon2) * mPorGradoLon;
        return Math.sqrt(dx * dx + dy * dy);
    }

    /**
     * Pondera los nodos de origen con una gaussiana centrada en el centro
     * cívico: de día más concentrada (comercio/trabajo), de noche más
     * dispersa hacia zonas residenciales. Devuelve la distribución
     * acumulada (CDF), lista para muestrear por búsqueda binaria.
     */
    private static double[] cdfOrigen(Grafo g, int[] candidatos, boolean dia) {
        double sigma = dia ? 700.0 : 2200.0;
        double[] pesos = new double[candidatos.length];
        double suma = 0.0;
        for (int i = 0; i < candidatos.length; i++) {
            int nodo = candidatos[i];
            double d = distanciaAproxM(g.lat[nodo], g.lon[nodo], CENTRO_LAT, CENTRO_LON);
            double w = Math.exp(-(d * d) / (2 * sigma * sigma)) + 0.05;
            pesos[i] = w;
            suma += w;
        }
        double[] cdf = new double[pesos.length];
        double acumulado = 0.0;
        for (int i = 0; i < pesos.length; i++) {
            acumulado += pesos[i] / suma;
            cdf[i] = acumulado;
        }
        cdf[cdf.length - 1] = 1.0; // evitar que el error de redondeo deje u fuera de rango
        return cdf;
    }

    private static int muestrear(double[] cdf, double u) {
        int lo = 0, hi = cdf.length - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cdf[mid] < u) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Genera {@code nAgentes} con nodo de origen, velocidad y tiempo de reacción. */
    public static Agente[] generar(Grafo g, int nAgentes, SplittableRandom rng,
                                    double pctMovilidadReducida, boolean dia,
                                    double reaccionMediaMin, int[] candidatos) {
        double[] cdf = cdfOrigen(g, candidatos, dia);
        Agente[] agentes = new Agente[nAgentes];
        for (int i = 0; i < nAgentes; i++) {
            int idx = muestrear(cdf, rng.nextDouble());
            int nodoOrigen = candidatos[idx];

            boolean movilidadReducida = rng.nextDouble() < pctMovilidadReducida;
            double velocidad = movilidadReducida
                    ? clamp(rng.nextGaussian() * 0.15 + 0.6, 0.3, 1.0)
                    : clamp(rng.nextGaussian() * 0.25 + 1.3, 0.6, 2.0);
            double tReaccion = clamp(rng.nextGaussian() * 2.0 + reaccionMediaMin, 0.0, 15.0);

            agentes[i] = new Agente(nodoOrigen, velocidad, tReaccion, movilidadReducida);
        }
        return agentes;
    }
}
