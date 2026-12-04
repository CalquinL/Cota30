package tsunami;

/** Línea base: corre todos los escenarios en un solo proceso, sin sockets. */
public final class Secuencial {
    private Secuencial() {}

    public static Acumulador ejecutar(Grafo g, int nEscenarios, int nAgentes,
                                       long masterSeed, double tiempoTsunamiMin) {
        Acumulador acc = new Acumulador(tiempoTsunamiMin);
        for (int i = 0; i < nEscenarios; i++) {
            long seed = Semillas.semilla(masterSeed, i);
            Simulacion.simularEscenarioRapido(g, seed, nAgentes, tiempoTsunamiMin, acc);
        }
        return acc;
    }
}
