package tsunami;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.DoubleBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Grafo peatonal en formato CSR (arrays, no objetos por nodo) cargado desde
 * {@code nodos.csv}/{@code aristas.csv}, con la elevación de cada nodo leída
 * directamente desde la memoria compartida mapeada (ver
 * {@link MemoriaCompartida}) — nunca copiada a un array propio del proceso.
 */
public final class Grafo {
    public static final double COTA_SEGURA_M = 30.0;

    public final int n;                 // cantidad de nodos
    public final int m;                 // cantidad de aristas lógicas (no dirigidas)
    public final long[] osmIds;
    public final double[] lat;
    public final double[] lon;

    // CSR: las aristas del nodo i están en [offsets[i], offsets[i+1]).
    // Paquete-privado (no `private`): Visualizacion itera estos arrays
    // directamente para dibujar las calles de fondo del mapa de calor.
    final int[] offsets;
    final int[] destinos;
    final double[] longitudes;
    final int[] edgeId;         // id de arista lógica (0..m-1) por entrada CSR

    private final DoubleBuffer elevacionesCompartidas;

    private Grafo(int n, int m, long[] osmIds, double[] lat, double[] lon,
                  int[] offsets, int[] destinos, double[] longitudes, int[] edgeId,
                  DoubleBuffer elevacionesCompartidas) {
        this.n = n;
        this.m = m;
        this.osmIds = osmIds;
        this.lat = lat;
        this.lon = lon;
        this.offsets = offsets;
        this.destinos = destinos;
        this.longitudes = longitudes;
        this.edgeId = edgeId;
        this.elevacionesCompartidas = elevacionesCompartidas;
    }

    public double elevacion(int nodo) {
        return elevacionesCompartidas.get(nodo);
    }

    public boolean esSeguro(int nodo) {
        return elevacion(nodo) >= COTA_SEGURA_M;
    }

    public static Grafo cargar(Path dataDir) throws IOException {
        List<Long> ids = new ArrayList<>();
        List<Double> lats = new ArrayList<>();
        List<Double> lons = new ArrayList<>();
        Map<Long, Integer> indice = new HashMap<>();

        try (BufferedReader r = Files.newBufferedReader(dataDir.resolve("nodos.csv"))) {
            r.readLine(); // encabezado
            String linea;
            int i = 0;
            while ((linea = r.readLine()) != null) {
                if (linea.isBlank()) continue;
                String[] p = linea.split(",");
                long id = Long.parseLong(p[0]);
                ids.add(id);
                lats.add(Double.parseDouble(p[1]));
                lons.add(Double.parseDouble(p[2]));
                indice.put(id, i);
                i++;
            }
        }

        int n = ids.size();
        long[] osmIds = new long[n];
        double[] lat = new double[n];
        double[] lon = new double[n];
        for (int i = 0; i < n; i++) {
            osmIds[i] = ids.get(i);
            lat[i] = lats.get(i);
            lon[i] = lons.get(i);
        }

        List<int[]> ejes = new ArrayList<>();   // [u, v] en índices densos
        List<Double> longitudesEjes = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(dataDir.resolve("aristas.csv"))) {
            r.readLine(); // encabezado
            String linea;
            while ((linea = r.readLine()) != null) {
                if (linea.isBlank()) continue;
                String[] p = linea.split(",");
                Integer iu = indice.get(Long.parseLong(p[0]));
                Integer iv = indice.get(Long.parseLong(p[1]));
                if (iu == null || iv == null) continue;
                ejes.add(new int[]{iu, iv});
                longitudesEjes.add(Double.parseDouble(p[2]));
            }
        }
        int m = ejes.size();

        int[] grado = new int[n];
        for (int[] e : ejes) {
            grado[e[0]]++;
            grado[e[1]]++;
        }
        int[] offsets = new int[n + 1];
        for (int i = 0; i < n; i++) offsets[i + 1] = offsets[i] + grado[i];

        int[] cursor = Arrays.copyOf(offsets, n + 1);
        int[] destinos = new int[2 * m];
        double[] longitudes = new double[2 * m];
        int[] edgeId = new int[2 * m];
        for (int eIdx = 0; eIdx < m; eIdx++) {
            int u = ejes.get(eIdx)[0];
            int v = ejes.get(eIdx)[1];
            double len = longitudesEjes.get(eIdx);

            int pu = cursor[u]++;
            destinos[pu] = v;
            longitudes[pu] = len;
            edgeId[pu] = eIdx;

            int pv = cursor[v]++;
            destinos[pv] = u;
            longitudes[pv] = len;
            edgeId[pv] = eIdx;
        }

        DoubleBuffer elev = MemoriaCompartida.mapearElevaciones(dataDir.resolve("elevaciones.bin"), n);

        return new Grafo(n, m, osmIds, lat, lon, offsets, destinos, longitudes, edgeId, elev);
    }

    private record NodoDist(double dist, int nodo) implements Comparable<NodoDist> {
        public int compareTo(NodoDist o) {
            return Double.compare(dist, o.dist);
        }
    }

    /**
     * Dijkstra multi-fuente: en vez de agregar un nodo virtual al grafo (como
     * en la versión Python con networkx), se inicializa la cola de prioridad
     * con TODOS los nodos seguros a distancia 0 a la vez — mismo algoritmo,
     * expresado de forma más directa con arrays. Un único recorrido calcula
     * la distancia de todos los nodos a la zona segura.
     *
     * @param aristaBloqueada boolean[m] o null si no hay calles bloqueadas.
     */
    public double[] distanciasZonaSegura(boolean[] aristaBloqueada) {
        double[] dist = new double[n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        PriorityQueue<NodoDist> pq = new PriorityQueue<>();
        for (int i = 0; i < n; i++) {
            if (esSeguro(i)) {
                dist[i] = 0.0;
                pq.add(new NodoDist(0.0, i));
            }
        }
        while (!pq.isEmpty()) {
            NodoDist actual = pq.poll();
            if (actual.dist() > dist[actual.nodo()]) continue; // entrada obsoleta
            int u = actual.nodo();
            for (int e = offsets[u]; e < offsets[u + 1]; e++) {
                if (aristaBloqueada != null && aristaBloqueada[edgeId[e]]) continue;
                int v = destinos[e];
                double nd = actual.dist() + longitudes[e];
                if (nd < dist[v]) {
                    dist[v] = nd;
                    pq.add(new NodoDist(nd, v));
                }
            }
        }
        return dist;
    }

    /**
     * Dijkstra "ingenuo" de un único agente: single-source COMPLETO desde
     * {@code origen} (visita todo el componente conexo, sin cortar camino al
     * primer nodo seguro) y recién al final toma el mínimo entre los nodos
     * seguros. A propósito no hace early-stop: así representa fielmente el
     * costo de "un Dijkstra por agente" — si cortara apenas encuentra el
     * primer nodo seguro, dejaría de ser comparable (sería casi tan barato
     * como el multi-fuente). Se usa solo para la comparación
     * naive-vs-optimizado; el camino rápido siempre usa
     * {@link #distanciasZonaSegura}.
     */
    public double distanciaIngenuaHastaSegura(int origen, boolean[] aristaBloqueada) {
        double[] dist = new double[n];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        dist[origen] = 0.0;
        PriorityQueue<NodoDist> pq = new PriorityQueue<>();
        pq.add(new NodoDist(0.0, origen));
        while (!pq.isEmpty()) {
            NodoDist actual = pq.poll();
            if (actual.dist() > dist[actual.nodo()]) continue;
            int u = actual.nodo();
            for (int e = offsets[u]; e < offsets[u + 1]; e++) {
                if (aristaBloqueada != null && aristaBloqueada[edgeId[e]]) continue;
                int v = destinos[e];
                double nd = actual.dist() + longitudes[e];
                if (nd < dist[v]) {
                    dist[v] = nd;
                    pq.add(new NodoDist(nd, v));
                }
            }
        }
        double minimo = Double.POSITIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            if (esSeguro(i) && dist[i] < minimo) minimo = dist[i];
        }
        return minimo;
    }
}
