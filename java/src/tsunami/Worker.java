package tsunami;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.file.Path;

/**
 * Proceso worker: carga el grafo UNA sola vez (no por tarea), se conecta al
 * coordinador, recibe su bloque de escenarios, lo procesa íntegramente en
 * este mismo proceso y devuelve una única línea con el resultado agregado.
 *
 * Uso: java -cp out tsunami.Worker <host> <puerto> <dataDir> [workerId]
 */
public final class Worker {
    public static void main(String[] args) throws Exception {
        String host = args[0];
        int puerto = Integer.parseInt(args[1]);
        Path dataDir = Path.of(args[2]);
        String id = args.length > 3 ? args[3] : "?";

        long t0 = System.nanoTime();
        Grafo g = Grafo.cargar(dataDir);
        double tCarga = (System.nanoTime() - t0) / 1e9;
        System.err.printf("[worker %s] pid=%d grafo cargado en %.3f s (%d nodos)%n",
                id, ProcessHandle.current().pid(), tCarga, g.n);

        try (Socket socket = new Socket(host, puerto);
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true)) {

            Protocolo.Job job = Protocolo.leerJob(in.readLine());

            long t1 = System.nanoTime();
            Acumulador acc = new Acumulador(job.tiempoTsunamiMin());
            for (int i = job.inicio(); i < job.fin(); i++) {
                long seed = Semillas.semilla(job.masterSeed(), i);
                Simulacion.simularEscenarioRapido(g, seed, job.nAgentes(), job.tiempoTsunamiMin(), acc);
            }
            double tCalculo = (System.nanoTime() - t1) / 1e9;
            System.err.printf("[worker %s] escenarios [%d,%d) en %.3f s%n", id, job.inicio(), job.fin(), tCalculo);

            out.println(Protocolo.escribirResultado(acc));
        }
    }
}
