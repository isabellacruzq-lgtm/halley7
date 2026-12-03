package halley7.concurrencia;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Mantiene la evidencia al día: ejecuta Haskell y publica el resultado como
 * una versión nueva SOLO si cambió algo.
 *
 *  - actualizar(): una vez, ahora mismo.
 *  - vigilar(cada): repite actualizar() cada cierto tiempo en un hilo aparte.
 *
 * Si Haskell falla (datos dañados, no instalado...) no se publica nada: la
 * versión actual sigue intacta y las consultas siguen funcionando con ella.
 * Cuando se publica una versión nueva, GestorEvidencia avisa a sus oyentes
 * (por ejemplo, ServicioAlertas para reevaluar las consultas con alertas).
 */
public final class ActualizadorEvidencia implements AutoCloseable {

    /** Qué pasó en una actualización. */
    public record Resultado(VersionEvidencia version, boolean esNueva) { }

    private static final System.Logger LOG = System.getLogger(ActualizadorEvidencia.class.getName());

    private final EjecutorHaskell haskell;
    private final GestorEvidencia gestor;
    private ScheduledExecutorService vigilante; // solo se toca dentro de synchronized

    public ActualizadorEvidencia(EjecutorHaskell haskell, GestorEvidencia gestor) {
        this.haskell = haskell;
        this.gestor = gestor;
    }

    /**
     * Ejecuta Haskell y publica el resultado. Dos llamadas a la vez se ponen en fila,
     * así nunca corren dos Haskell juntos ni se publica dos veces lo mismo.
     */
    public synchronized Resultado actualizar() throws ConsultaException {
        int antes = gestor.todas().size();
        Path generado = haskell.generar();
        try {
            VersionEvidencia version = gestor.publicar(generado);
            return new Resultado(version, gestor.todas().size() > antes);
        } catch (IOException | IllegalArgumentException e) {
            throw new ConsultaException("Haskell generó un archivo que no se pudo publicar: " + e.getMessage(), e);
        } finally {
            try {
                Files.deleteIfExists(generado);
            } catch (IOException ignorado) {
                // un archivo temporal que no se borra no afecta al resultado
            }
        }
    }

    /** Llama a actualizar() ahora y después cada "cada". Un error se registra y se reintenta en el siguiente turno. */
    public synchronized void vigilar(Duration cada) {
        if (vigilante != null) {
            throw new IllegalStateException("Ya se está vigilando la evidencia.");
        }
        vigilante = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "actualizador-evidencia");
            t.setDaemon(true);
            return t;
        });
        vigilante.scheduleWithFixedDelay(this::turno, 0, cada.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void turno() {
        try {
            Resultado r = actualizar();
            if (r.esNueva()) {
                LOG.log(System.Logger.Level.INFO, "Evidencia nueva: versión " + r.version().numero());
            }
        } catch (ConsultaException | RuntimeException e) {
            // si esto lanzara, scheduleWithFixedDelay dejaría de repetir: por eso se captura todo
            LOG.log(System.Logger.Level.WARNING, "No se pudo actualizar la evidencia: " + e.getMessage());
        }
    }

    @Override
    public synchronized void close() {
        if (vigilante != null) {
            vigilante.shutdownNow();
            vigilante = null;
        }
    }
}
