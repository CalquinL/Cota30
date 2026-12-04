package tsunami;

import java.nio.file.Path;

/** Prueba rápida con un grafo sintético (grilla), sin depender de datos
 * reales, antes de correr contra Iquique. Análoga a test_sintetico.py. */
public final class PruebaSintetica {
    public static void main(String[] args) throws Exception {
        Path dataDir = Path.of(args.length > 0 ? args[0] : "sintetico");
        Grafo g = Grafo.cargar(dataDir);
        System.out.println("nodos=" + g.n + " aristas=" + g.m);

        int seguros = 0, enRiesgo = 0;
        for (int i = 0; i < g.n; i++) if (g.esSeguro(i)) seguros++; else enRiesgo++;
        System.out.println("seguros=" + seguros + " enRiesgo=" + enRiesgo);
        if (seguros == 0 || seguros == g.n) throw new AssertionError("zona segura vacía o total");

        double[] dist = g.distanciasZonaSegura(null);
        int infinitos = 0;
        for (double d : dist) if (!Double.isFinite(d)) infinitos++;
        System.out.println("nodos con distancia infinita (grafo conectado, debería ser 0): " + infinitos);
        if (infinitos != 0) throw new AssertionError("grafo conectado: no debería haber distancias infinitas");

        Acumulador r1 = new Acumulador(20.0);
        Simulacion.simularEscenarioRapido(g, 1L, 800, 20.0, r1);
        System.out.println("escenario rapido: agentes=" + r1.nAgentesTotal + " noAlcanzo=" + r1.nNoAlcanzoTotal);
        if (r1.nNoAlcanzoTotal < 0 || r1.nNoAlcanzoTotal > r1.nAgentesTotal) throw new AssertionError("conteo inválido");
        long totalGrid = 0;
        for (long[] c : r1.grid.values()) totalGrid += c[0];
        if (totalGrid != r1.nAgentesTotal) throw new AssertionError("la grilla no suma el total de agentes");

        long[] naive = Simulacion.simularEscenarioNaive(g, 1L, 50, 20.0);
        System.out.println("naive: agentes=" + naive[0] + " noAlcanzo=" + naive[1]);

        Acumulador sec = Secuencial.ejecutar(g, 12, 200, 7L, 20.0);
        System.out.println("secuencial: agentes=" + sec.nAgentesTotal + " noAlcanzo=" + sec.nNoAlcanzoTotal
                + " pct=" + sec.pctNoAlcanzo());

        // Determinismo: dos corridas con la misma master seed deben dar lo mismo.
        Acumulador sec2 = Secuencial.ejecutar(g, 12, 200, 7L, 20.0);
        if (sec.nNoAlcanzoTotal != sec2.nNoAlcanzoTotal || sec.nAgentesTotal != sec2.nAgentesTotal) {
            throw new AssertionError("no determinista: dos corridas con la misma semilla dieron distinto");
        }

        System.out.println("\nTODAS LAS PRUEBAS SINTETICAS (JAVA) PASARON");
    }
}
