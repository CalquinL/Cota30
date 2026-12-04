package tsunami;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Nivel 1 (tareas) + nivel 3 (reducción): lanza {@code nProcesos} JVMs
 * worker independientes, reparte los escenarios en bloques contiguos (misma
 * idea que el chunksize de la versión Python), y combina los resultados
 * parciales que cada worker devuelve por socket.
 */
public final class Coordinador {
    private Coordinador() {}

    public static Acumulador ejecutar(Path dataDir, int nEscenarios, int nAgentes,
                                       int nProcesos, long masterSeed, double tiempoTsunamiMin) throws IOException {
        nProcesos = Math.max(1, Math.min(nProcesos, Runtime.getRuntime().availableProcessors()));

        try (ServerSocket servidor = new ServerSocket(0)) {
            servidor.setSoTimeout(60_000);
            int puerto = servidor.getLocalPort();

            String javaExe = System.getProperty("java.home") + File.separator + "bin" + File.separator + "java";
            String classpath = System.getProperty("java.class.path");

            List<Process> procesos = new ArrayList<>();
            for (int k = 0; k < nProcesos; k++) {
                ProcessBuilder pb = new ProcessBuilder(javaExe, "-cp", classpath, "tsunami.Worker",
                        "127.0.0.1", String.valueOf(puerto), dataDir.toString(), String.valueOf(k));
                pb.inheritIO(); // stdout/stderr del worker visibles en la consola (demo)
                procesos.add(pb.start());
            }

            // Aceptar TODAS las conexiones antes de mandar ningún trabajo: si
            // se hiciera accept->send->read de a uno, cada worker quedaría
            // esperando en la cola de conexiones hasta que el anterior
            // terminara por completo — serializando todo el "paralelismo".
            List<Socket> sockets = new ArrayList<>(nProcesos);
            List<BufferedReader> entradas = new ArrayList<>(nProcesos);
            List<PrintWriter> salidas = new ArrayList<>(nProcesos);
            for (int k = 0; k < nProcesos; k++) {
                Socket socket = servidor.accept();
                sockets.add(socket);
                entradas.add(new BufferedReader(new InputStreamReader(socket.getInputStream())));
                salidas.add(new PrintWriter(new OutputStreamWriter(socket.getOutputStream()), true));
            }

            // Repartir escenarios en bloques contiguos y enviar el trabajo a
            // TODOS los workers antes de leer ninguna respuesta, para que
            // calculen de verdad en paralelo.
            int base = nEscenarios / nProcesos;
            int resto = nEscenarios % nProcesos;
            int siguiente = 0;
            for (int k = 0; k < nProcesos; k++) {
                int tam = base + (k < resto ? 1 : 0);
                int inicio = siguiente;
                int fin = siguiente + tam;
                siguiente = fin;
                salidas.get(k).println(Protocolo.escribirJob(new Protocolo.Job(masterSeed, nAgentes, tiempoTsunamiMin, inicio, fin)));
            }

            Acumulador agregado = new Acumulador(tiempoTsunamiMin);
            for (int k = 0; k < nProcesos; k++) {
                String respuesta = entradas.get(k).readLine();
                agregado.combinar(Protocolo.leerResultado(respuesta, tiempoTsunamiMin));
                sockets.get(k).close();
            }

            for (Process p : procesos) {
                try {
                    if (!p.waitFor(30, TimeUnit.SECONDS)) p.destroyForcibly();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return agregado;
        }
    }
}
