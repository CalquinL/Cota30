package tsunami;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

/** Mapa de calor, histograma y gráficos de speedup/eficiencia, con Java2D puro. */
public final class Visualizacion {
    private Visualizacion() {}

    public static void mapaCalor(Grafo g, Acumulador acc, Path destino,
                                  double gridSizeM, int minAgentesCelda) throws IOException {
        double latMin = Double.MAX_VALUE, latMax = -Double.MAX_VALUE;
        double lonMin = Double.MAX_VALUE, lonMax = -Double.MAX_VALUE;
        for (int i = 0; i < g.n; i++) {
            latMin = Math.min(latMin, g.lat[i]);
            latMax = Math.max(latMax, g.lat[i]);
            lonMin = Math.min(lonMin, g.lon[i]);
            lonMax = Math.max(lonMax, g.lon[i]);
        }
        double margen = 0.06;
        double dlat = latMax - latMin, dlon = lonMax - lonMin;
        latMin -= dlat * margen;
        latMax += dlat * margen;
        lonMin -= dlon * margen;
        lonMax += dlon * margen;

        double latMed = (latMin + latMax) / 2;
        double mPorGradoLat = 111_320.0;
        double mPorGradoLon = 111_320.0 * Math.cos(Math.toRadians(latMed));
        double altoM = (latMax - latMin) * mPorGradoLat;
        double anchoM = (lonMax - lonMin) * mPorGradoLon;
        int alto = 900;
        int ancho = Math.max(420, (int) (alto * anchoM / altoM));

        Graficos.Marco m = Graficos.crearMarco(ancho, alto, "Mapa de riesgo de evacuación por sector",
                "Longitud", "", lonMin, lonMax, latMin, latMax);

        m.g().setColor(new Color(205, 205, 205));
        for (int u = 0; u < g.n; u++) {
            for (int e = g.offsets[u]; e < g.offsets[u + 1]; e++) {
                int v = g.destinos[e];
                m.g().drawLine(m.px(g.lon[u]), m.py(g.lat[u]), m.px(g.lon[v]), m.py(g.lat[v]));
            }
        }

        for (Map.Entry<Long, long[]> entrada : acc.grid.entrySet()) {
            long[] v = entrada.getValue();
            if (v[0] < minAgentesCelda) continue;
            double prob = (double) v[1] / v[0];
            int cx = Simulacion.celdaX(entrada.getKey());
            int cy = Simulacion.celdaY(entrada.getKey());
            double latC = Agentes.CENTRO_LAT + ((cy + 0.5) * gridSizeM) / mPorGradoLat;
            double lonC = Agentes.CENTRO_LON + ((cx + 0.5) * gridSizeM) / mPorGradoLon;
            int px = m.px(lonC), py = m.py(latC);
            int radio = (int) Math.min(13, 4 + v[0] / 6.0);
            m.g().setColor(Graficos.colorRampaRojo(prob));
            m.g().fillOval(px - radio, py - radio, radio * 2, radio * 2);
            m.g().setColor(new Color(0, 0, 0, 70));
            m.g().drawOval(px - radio, py - radio, radio * 2, radio * 2);
        }

        Graficos.guardar(m, destino);
    }

    public static void histograma(Acumulador acc, Path destino) throws IOException {
        int nBins = acc.histBins.length;
        double maxCount = 1;
        for (int c : acc.histBins) maxCount = Math.max(maxCount, c);

        Graficos.Marco m = Graficos.crearMarco(820, 500, "Distribución de tiempos de evacuación",
                "Tiempo de evacuación (min)", "", 0, nBins, 0, maxCount * 1.12);
        double[] x = new double[nBins];
        double[] alturas = new double[nBins];
        for (int i = 0; i < nBins; i++) {
            x[i] = i;
            alturas[i] = acc.histBins[i];
        }
        Graficos.barras(m, x, alturas, 0.92, new Color(70, 130, 180));
        Graficos.guardar(m, destino);
    }

    public static void graficoSpeedup(double[] procesos, double[] speedupReal, Path destino) throws IOException {
        double maxP = procesos[procesos.length - 1] + 1;
        Graficos.Marco m = Graficos.crearMarco(700, 500, "Speedup real vs. ideal", "Procesos", "",
                0, maxP, 0, maxP);
        Graficos.plotPunteada(m, new double[]{0, maxP}, new double[]{0, maxP}, new Color(150, 150, 150));
        Graficos.plotLinea(m, procesos, speedupReal, new Color(31, 119, 180), true, null);
        Graficos.guardar(m, destino);
    }

    public static void graficoEscalabilidad(double[] nAgentes, double[] tiempos, Path destino) throws IOException {
        double maxX = nAgentes[nAgentes.length - 1] * 1.05;
        double maxY = 1;
        for (double t : tiempos) maxY = Math.max(maxY, t);
        Graficos.Marco m = Graficos.crearMarco(700, 500, "Escalabilidad: tiempo vs. cantidad de agentes",
                "Agentes por escenario", "", 0, maxX, 0, maxY * 1.15);
        Graficos.plotLinea(m, nAgentes, tiempos, new Color(46, 139, 87), true, null);
        Graficos.guardar(m, destino);
    }

    public static void graficoEficiencia(double[] procesos, double[] eficiencia, Path destino) throws IOException {
        double maxP = procesos[procesos.length - 1] + 1;
        Graficos.Marco m = Graficos.crearMarco(700, 500, "Eficiencia vs. número de procesos", "Procesos", "",
                0, maxP, 0, 1.15);
        Graficos.plotPunteada(m, new double[]{0, maxP}, new double[]{1, 1}, new Color(150, 150, 150));
        Graficos.plotLinea(m, procesos, eficiencia, new Color(230, 126, 34), true, null);
        Graficos.guardar(m, destino);
    }
}
