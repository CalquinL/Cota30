package tsunami;

import java.util.HashMap;
import java.util.Map;

/**
 * Resultado agregado (reducción) de uno o más escenarios: conteos totales,
 * histograma de tiempos de llegada por bins de 1 minuto, y grilla espacial
 * para el mapa de calor. Cada worker acumula el suyo localmente; el
 * coordinador los combina con {@link #combinar} — la reducción (nivel 3).
 */
public final class Acumulador {
    public long nAgentesTotal = 0;
    public long nNoAlcanzoTotal = 0;
    public final int[] histBins; // bins de 1 minuto: [0,1), [1,2), ..., último bin = "casi al límite"

    /** celda empaquetada (cx,cy) -> [total, fallo] */
    public final Map<Long, long[]> grid = new HashMap<>();

    public Acumulador(double tiempoTsunamiMin) {
        this.histBins = new int[(int) Math.ceil(tiempoTsunamiMin) + 1];
    }

    public void combinar(Acumulador otro) {
        nAgentesTotal += otro.nAgentesTotal;
        nNoAlcanzoTotal += otro.nNoAlcanzoTotal;
        for (int i = 0; i < histBins.length && i < otro.histBins.length; i++) {
            histBins[i] += otro.histBins[i];
        }
        for (Map.Entry<Long, long[]> e : otro.grid.entrySet()) {
            long[] acc = grid.computeIfAbsent(e.getKey(), k -> new long[2]);
            acc[0] += e.getValue()[0];
            acc[1] += e.getValue()[1];
        }
    }

    public double pctNoAlcanzo() {
        return nAgentesTotal == 0 ? 0.0 : (double) nNoAlcanzoTotal / nAgentesTotal;
    }
}
