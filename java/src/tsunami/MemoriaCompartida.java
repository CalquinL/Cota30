package tsunami;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;
import java.nio.DoubleBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;

/**
 * Memoria compartida real entre procesos JVM: mapea {@code elevaciones.bin}
 * en memoria (sin copiarlo al heap de cada proceso) vía
 * {@link FileChannel#map}. Cada worker lo adjunta una sola vez al arrancar —
 * equivalente directo de {@code multiprocessing.shared_memory} en la versión
 * Python (nivel 4 de paralelización).
 */
public final class MemoriaCompartida {
    private MemoriaCompartida() {}

    public static DoubleBuffer mapearElevaciones(Path archivo, int nNodos) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(archivo.toFile(), "r");
             FileChannel canal = raf.getChannel()) {
            long bytes = (long) nNodos * Double.BYTES;
            MappedByteBuffer buf = canal.map(FileChannel.MapMode.READ_ONLY, 0, bytes);
            buf.order(ByteOrder.LITTLE_ENDIAN);
            // El mapeo sigue siendo válido aunque se cierre el canal/archivo:
            // el buffer mapeado es independiente del descriptor de archivo.
            return buf.asDoubleBuffer();
        }
    }
}
