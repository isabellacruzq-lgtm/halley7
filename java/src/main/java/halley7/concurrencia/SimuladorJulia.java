package halley7.concurrencia;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Lanza y detiene el simulador de Julia (C3) como un proceso aparte.
 * Equivale a escribir, dentro de la carpeta julia:
 *     julia --project=. simulador.jl 2 http://127.0.0.1:PUERTO/api/evidencia 0
 * (una lectura cada 2 segundos, sin parar, hasta que se detenga).
 * Lo que Julia escribe en pantalla se guarda en un archivo de registro.
 */
public final class SimuladorJulia implements AutoCloseable {

    private final String comando;
    private final Path carpetaJulia;
    private final Path registro;
    private final int puerto;
    private Process proceso;

    public SimuladorJulia(String comando, Path carpetaJulia, Path registro, int puerto) {
        this.comando = comando;
        this.carpetaJulia = carpetaJulia.toAbsolutePath().normalize();
        this.registro = registro.toAbsolutePath().normalize();
        this.puerto = puerto;
    }

    public synchronized boolean activo() {
        return proceso != null && proceso.isAlive();
    }

    public Path registro() {
        return registro;
    }

    public synchronized void iniciar(int segundosEntreLecturas) throws IOException {
        if (activo()) {
            throw new IllegalStateException("El simulador ya está corriendo.");
        }
        ProcessBuilder pb = new ProcessBuilder(List.of(
            comando, "--project=.", "simulador.jl", String.valueOf(segundosEntreLecturas),
            "http://127.0.0.1:" + puerto + "/api/evidencia", "0"));
        pb.directory(carpetaJulia.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(registro.toFile());
        try {
            proceso = pb.start();
        } catch (IOException e) {
            throw new IOException("No pude ejecutar Julia ('" + comando + "'). ¿Está instalado y en el PATH? " + e.getMessage(), e);
        }
    }

    public synchronized void detener() {
        if (proceso != null) {
            proceso.destroy(); // Julia conserva sus pendientes y los reintenta la próxima vez
            proceso = null;
        }
    }

    @Override
    public void close() {
        detener();
    }
}
