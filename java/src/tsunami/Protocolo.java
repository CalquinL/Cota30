package tsunami;

import java.util.Map;
import java.util.StringJoiner;

/**
 * Protocolo de texto plano, una línea por mensaje, entre el coordinador y
 * cada worker (sin JSON ni librerías externas): un pedido de trabajo
 * (rango de escenarios) y una única respuesta agregada por worker.
 */
public final class Protocolo {
    private Protocolo() {}

    public record Job(long masterSeed, int nAgentes, double tiempoTsunamiMin, int inicio, int fin) {}

    public static String escribirJob(Job job) {
        return "JOB|" + job.masterSeed() + "|" + job.nAgentes() + "|" + job.tiempoTsunamiMin()
                + "|" + job.inicio() + "|" + job.fin();
    }

    public static Job leerJob(String linea) {
        String[] p = linea.split("\\|");
        return new Job(Long.parseLong(p[1]), Integer.parseInt(p[2]), Double.parseDouble(p[3]),
                Integer.parseInt(p[4]), Integer.parseInt(p[5]));
    }

    public static String escribirResultado(Acumulador acc) {
        StringJoiner bins = new StringJoiner(",");
        for (int b : acc.histBins) bins.add(Integer.toString(b));

        StringJoiner grid = new StringJoiner(";");
        for (Map.Entry<Long, long[]> e : acc.grid.entrySet()) {
            long[] v = e.getValue();
            grid.add(Simulacion.celdaX(e.getKey()) + ":" + Simulacion.celdaY(e.getKey()) + ":" + v[0] + ":" + v[1]);
        }

        return "RESULT|" + acc.nAgentesTotal + "|" + acc.nNoAlcanzoTotal + "|" + bins + "|" + grid;
    }

    public static Acumulador leerResultado(String linea, double tiempoTsunamiMin) {
        String[] p = linea.split("\\|", -1);
        Acumulador acc = new Acumulador(tiempoTsunamiMin);
        acc.nAgentesTotal = Long.parseLong(p[1]);
        acc.nNoAlcanzoTotal = Long.parseLong(p[2]);

        if (!p[3].isEmpty()) {
            String[] bins = p[3].split(",");
            for (int i = 0; i < bins.length && i < acc.histBins.length; i++) {
                acc.histBins[i] = Integer.parseInt(bins[i]);
            }
        }
        if (p.length > 4 && !p[4].isEmpty()) {
            for (String entrada : p[4].split(";")) {
                String[] c = entrada.split(":");
                int cx = Integer.parseInt(c[0]);
                int cy = Integer.parseInt(c[1]);
                long total = Long.parseLong(c[2]);
                long fallo = Long.parseLong(c[3]);
                long celda = ((long) cx << 32) | (cy & 0xFFFFFFFFL);
                acc.grid.put(celda, new long[]{total, fallo});
            }
        }
        return acc;
    }
}
