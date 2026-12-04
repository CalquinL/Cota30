package tsunami;

/**
 * Derivación determinista de semillas por escenario, sin depender de numpy:
 * equivalente a {@code np.random.SeedSequence(masterSeed).spawn(n)} de la
 * versión Python. El escenario {@code i} siempre obtiene la misma semilla
 * sin importar qué worker lo procese ni en qué orden termine — lo que
 * garantiza que secuencial y paralelo den exactamente el mismo resultado.
 *
 * Usa SplitMix64 (el mismo algoritmo que usa internamente
 * {@link java.util.SplittableRandom} para generar sub-flujos independientes).
 */
public final class Semillas {
    private Semillas() {}

    private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

    private static long splitmix64(long x) {
        long z = x;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** Semilla determinista para el escenario {@code indice} (0-based). */
    public static long semilla(long masterSeed, int indice) {
        return splitmix64(masterSeed + (long) indice * GOLDEN_GAMMA);
    }
}
