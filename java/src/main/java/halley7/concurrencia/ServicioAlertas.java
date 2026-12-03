package halley7.concurrencia;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Avisa a los investigadores cuando llega evidencia que cambia la respuesta
 * de una pregunta suya anterior.
 *
 * Cuando se publica una versión nueva:
 *  1. Se buscan las consultas con alertas activas hechas con una versión anterior.
 *  2. Cada una se vuelve a preguntar a Prolog con la versión nueva.
 *  3. Se compara con la última respuesta conocida (huella: estado + evidencia + datos).
 *  4. Si es distinta se guarda una alerta; si es igual NO se guarda nada.
 *
 * Usa su PROPIO grupo de hilos, así que reevaluar no ocupa los hilos de las
 * consultas normales y no las retrasa.
 */
public final class ServicioAlertas implements AutoCloseable {

    private static final Logger LOG = Logger.getLogger(ServicioAlertas.class.getName());

    private final MotorConsultas motor;
    private final ConsultaRepository consultas;
    private final AlertaRepository alertas;
    private final ExecutorService pool;

    public ServicioAlertas(MotorConsultas motor, ConsultaRepository consultas, AlertaRepository alertas, int hilos) {
        this.motor = motor;
        this.consultas = consultas;
        this.alertas = alertas;
        this.pool = Executors.newFixedThreadPool(hilos, fabricaDeHilos());
    }

    /** Hace que cada versión publicada en el gestor dispare la reevaluación automáticamente. */
    public void escuchar(GestorEvidencia gestor) {
        gestor.alPublicar(this::reevaluar);
    }

    /**
     * Reevalúa las consultas suscritas con la versión nueva.
     * Devuelve (sin bloquear) la lista de alertas NUEVAS que se crearon.
     */
    @SuppressWarnings("rawtypes")
    public CompletableFuture<List<Alerta>> reevaluar(VersionEvidencia nueva) {
        return CompletableFuture.supplyAsync(() -> suscritas(nueva), pool).thenCompose(suscritas -> {
            List<CompletableFuture<Optional<Alerta>>> tareas = new ArrayList<>();
            for (Consulta c : suscritas) {
                tareas.add(CompletableFuture.supplyAsync(() -> evaluar(c, nueva), pool));
            }
            return CompletableFuture.allOf(tareas.toArray(new CompletableFuture[0])).thenApply(ignorado ->
                tareas.stream().map(CompletableFuture::join).flatMap(Optional::stream).toList());
        });
    }

    private List<Consulta> suscritas(VersionEvidencia nueva) {
        try {
            consultas.registrarVersion(nueva); // la alerta guarda una referencia a esta versión
            return consultas.suscritasAnterioresA(nueva.numero());
        } catch (SQLException e) {
            throw new IllegalStateException("No pude leer las suscripciones: " + e.getMessage(), e);
        }
    }

    /** Evalúa UNA consulta. Cualquier error se registra y no detiene a las demás. */
    private Optional<Alerta> evaluar(Consulta consulta, VersionEvidencia nueva) {
        try {
            RespuestaConsulta ahora = motor.consultar(nueva, consulta.pregunta());

            Optional<String> ultimaAlertada = alertas.ultimaRespuestaAlertada(consulta.id());
            RespuestaConsulta base = ultimaAlertada.isPresent()
                ? RespuestaConsulta.desdeJson(ultimaAlertada.get())
                : consulta.respuesta();
            int versionBase = Math.max(consulta.numeroVersion(), alertas.ultimaVersionAlertada(consulta.id()));

            if (ahora.huella().equals(base.huella())) {
                return Optional.empty(); // nada relevante cambió: sin alerta
            }
            return alertas.crear(consulta.id(), consulta.idInvestigador(), versionBase, nueva.numero(),
                                 mensaje(consulta, base, ahora, nueva), ahora.json());
        } catch (Exception e) {
            LOG.log(Level.WARNING, "No pude reevaluar la consulta " + consulta.id() + ": " + e.getMessage(), e);
            return Optional.empty();
        }
    }

    private static String mensaje(Consulta c, RespuestaConsulta antes, RespuestaConsulta ahora, VersionEvidencia v) {
        String detalle = antes.estado().equals(ahora.estado())
            ? "la evidencia relacionada cambió (el estado sigue siendo '" + ahora.estado() + "')"
            : "la respuesta pasó de '" + antes.estado() + "' a '" + ahora.estado() + "'";
        return "Consulta #" + c.id() + ": " + detalle + " con la versión " + v.numero() + " de la evidencia.";
    }

    /** Alertas de un investigador (por defecto las que todavía no ha visto). */
    public List<Alerta> alertasDe(Investigador investigador, boolean soloPendientes) throws SQLException {
        return alertas.listarPorInvestigador(investigador.id(), soloPendientes);
    }

    public boolean marcarEntregada(long idAlerta) throws SQLException {
        return alertas.marcarEntregada(idAlerta);
    }

    @Override
    public void close() {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(30, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException e) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private static ThreadFactory fabricaDeHilos() {
        AtomicInteger contador = new AtomicInteger(1);
        return tarea -> {
            Thread t = new Thread(tarea, "alertas-" + contador.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
    }
}
