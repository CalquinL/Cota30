package tsunami;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Utilidades Java2D para gráficos simples (líneas, barras, dispersión), sin
 * ninguna librería externa — equivalente artesanal de lo que hace matplotlib
 * en la versión Python.
 */
public final class Graficos {
    private Graficos() {}

    private static final Color FONDO = Color.WHITE;
    private static final Color EJE = new Color(60, 60, 60);
    private static final Color GRID = new Color(225, 225, 225);
    private static final Font FUENTE_TITULO = new Font("SansSerif", Font.BOLD, 16);
    private static final Font FUENTE_EJE = new Font("SansSerif", Font.PLAIN, 12);

    public record Marco(BufferedImage img, Graphics2D g, int x0, int y0, int x1, int y1,
                         double xMin, double xMax, double yMin, double yMax) {
        int px(double x) { return (int) Math.round(x0 + (x - xMin) / (xMax - xMin) * (x1 - x0)); }
        int py(double y) { return (int) Math.round(y0 - (y - yMin) / (yMax - yMin) * (y0 - y1)); }
    }

    public static Marco crearMarco(int w, int h, String titulo, String xLabel, String yLabel,
                                    double xMin, double xMax, double yMin, double yMax) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(FONDO);
        g.fillRect(0, 0, w, h);

        int x0 = 70, x1 = w - 30, y0 = h - 55, y1 = 50;

        g.setColor(EJE);
        g.setFont(FUENTE_TITULO);
        g.drawString(titulo, x0, 28);

        g.setFont(FUENTE_EJE);
        g.setColor(GRID);
        for (int i = 0; i <= 4; i++) {
            int y = y0 - i * (y0 - y1) / 4;
            g.draw(new Line2D.Double(x0, y, x1, y));
        }
        g.setColor(EJE);
        g.draw(new Line2D.Double(x0, y0, x1, y0));
        g.draw(new Line2D.Double(x0, y0, x0, y1));

        Marco m = new Marco(img, g, x0, y0, x1, y1, xMin, xMax, yMin, yMax);

        g.setColor(EJE);
        for (int i = 0; i <= 4; i++) {
            double yv = yMin + (yMax - yMin) * i / 4.0;
            int y = m.py(yv);
            String etiqueta = Math.abs(yv) >= 100 ? String.format("%,.0f", yv) : String.format("%.2f", yv);
            g.drawString(etiqueta, x0 - 10 - g.getFontMetrics().stringWidth(etiqueta), y + 4);
        }
        g.drawString(xLabel, (x0 + x1) / 2 - g.getFontMetrics().stringWidth(xLabel) / 2, h - 18);
        return m;
    }

    public static void plotLinea(Marco m, double[] x, double[] y, Color color, boolean marcadores, String etiquetaValores) {
        m.g().setColor(color);
        m.g().setStroke(new BasicStroke(2.2f));
        for (int i = 0; i < x.length - 1; i++) {
            m.g().draw(new Line2D.Double(m.px(x[i]), m.py(y[i]), m.px(x[i + 1]), m.py(y[i + 1])));
        }
        if (marcadores) {
            for (int i = 0; i < x.length; i++) {
                double px = m.px(x[i]), py = m.py(y[i]);
                m.g().fill(new Ellipse2D.Double(px - 4, py - 4, 8, 8));
            }
        }
    }

    public static void plotPunteada(Marco m, double[] x, double[] y, Color color) {
        Graphics2D g = m.g();
        g.setColor(color);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{6, 5}, 0));
        for (int i = 0; i < x.length - 1; i++) {
            g.draw(new Line2D.Double(m.px(x[i]), m.py(y[i]), m.px(x[i + 1]), m.py(y[i + 1])));
        }
    }

    public static void barras(Marco m, double[] x, double[] alturas, double ancho, Color color) {
        m.g().setColor(color);
        for (int i = 0; i < x.length; i++) {
            int px = m.px(x[i]);
            int pAncho = Math.max(1, m.px(x[i] + ancho) - m.px(x[i]) - 1);
            int py = m.py(alturas[i]);
            int base = m.py(0);
            m.g().fillRect(px, Math.min(py, base), pAncho, Math.abs(base - py));
        }
    }

    public static void guardar(Marco m, Path destino) throws IOException {
        m.g().dispose();
        destino.getParent().toFile().mkdirs();
        ImageIO.write(m.img(), "png", destino.toFile());
    }

    /** Rampa de color blanco -> rojo oscuro (imita el colormap "Reds" de matplotlib). */
    public static Color colorRampaRojo(double t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) (255 - t * (255 - 103));
        int g = (int) (245 - t * (245 - 0));
        int b = (int) (240 - t * (240 - 13));
        return new Color(r, g, b);
    }
}
