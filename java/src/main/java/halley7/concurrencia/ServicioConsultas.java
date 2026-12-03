package halley7.concurrencia;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Atiende las consultas de VARIOS investigadores a la vez.
 *
 * Cómo funciona:
 *  1. consultar() toma YA la versión actual de la evidencia: esa versión queda
 *     asignada a la consulta, pase lo que pase después.
 *  2. La consulta se entrega a un "pool" de hilos (ExecutorService) y consultar()
 *     devuelve enseguida un CompletableFuture: quien pregunta no se queda bloqueado.
 *  3. El hilo del pool guarda la consulta en MySQL, ejecuta Prolog con ESA versión
 *     y guarda el resultado.
 *  4. Si algo falla, solo esa consulta queda en estado ERROR; las demás siguen.
 *
 * No hay variables compartidas que se modifiquen: cada consulta usa su propia
 * conexión JDBC, su propio proceso Prolog y un archivo de evidencia inmutable.
 */
public final class ServicioConsultas implements AutoCloseable {

    private final GestorEvidencia gestor;
    private final MotorConsultas motor;
    private final ConsultaRepository repositorio;
    private final ExecutorService pool;
    private final CustodiaIntegrada custodia;

    public ServicioConsultas(GestorEvidencia gestor, MotorConsultas motor, ConsultaRepository repositorio, int hilos) {
        this(gestor, motor, repositorio, hilos, null);
    }

    public ServicioConsultas(GestorEvidencia gestor, MotorConsultas motor, ConsultaRepository repositorio, int hilos, CustodiaIntegrada custodia) {
        this.custodia = custodia;
        this.gestor = gestor;
        this.motor = motor;
        this.repositorio = repositorio;
        this.pool = Executors.newFixedThreadPool(hilos, fabricaDeHilos());
    }

    /**
     * Lanza una consulta y devuelve un futuro con el resultado.
     * El futuro termina con la Consulta en estado COMPLETADA o ERROR; solo termina
     * con excepción si MySQL mismo falla (no se pudo ni registrar el error).
     *
     * @param pregunta pregunta en JSON, por ejemplo {"tipo":"energia","modulo":"COM","hora":"..."}
     * @param alertas  true si quiere aviso cuando llegue evidencia que cambie la respuesta
     */
    public CompletableFuture<Consulta> consultar(Investigador investigador, String pregunta, boolean alertas) {
        VersionEvidencia version = gestor.actual(); // <-- la versión se asigna AQUÍ, en el momento de preguntar
        return CompletableFuture.supplyAsync(() -> ejecutar(investigador, pregunta, alertas, version), pool);
    }

    private Consulta ejecutar(Investigador inv, String pregunta, boolean alertas, VersionEvidencia version) {
        long id;
        try {
            repositorio.registrarVersion(version);
            id = repositorio.crear(inv.id(), pregunta, version.numero(), alertas);
        } catch (SQLException e) {
            throw new IllegalStateException("No pude registrar la consulta en MySQL: " + e.getMessage(), e);
        }
        try {
            validarPregunta(pregunta);
            repositorio.marcarEnCurso(id);
            if (custodia != null) {
                custodia.completar(id, inv, version, pregunta);
            } else {
                RespuestaConsulta respuesta = motor.consultar(version, pregunta);
                repositorio.marcarCompletada(id, respuesta);
            }
        } catch (Exception | Error e) {
            // Cualquier fallo se guarda en ESTA consulta y no afecta a las demás.
            try {
                repositorio.marcarError(id, mensajeDe(e));
            } catch (SQLException sql) {
                throw new IllegalStateException("La consulta " + id + " falló (" + mensajeDe(e)
                    + ") y tampoco pude guardar el error: " + sql.getMessage(), sql);
            }
        }
        try {
            return repositorio.buscar(id).orElseThrow();
        } catch (SQLException e) {
            throw new IllegalStateException("No pude leer la consulta " + id + ": " + e.getMessage(), e);
        }
    }

    /** Pide alertas para una consulta ya completada. */
    public boolean activarAlertas(long idConsulta) throws SQLException {
        return repositorio.activarAlertas(idConsulta);
    }

    public Optional<Consulta> recuperar(long idConsulta) throws SQLException {
        return repositorio.buscar(idConsulta);
    }

    /** Consultas hechas antes por un investigador. */
    public List<Consulta> historial(Investigador investigador) throws SQLException {
        return repositorio.listarPorInvestigador(investigador.id());
    }

    /** Termina el servicio: espera a que acaben las consultas en curso. */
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

    private static void validarPregunta(String pregunta) throws ConsultaException {
        try {
            if (!(Json.leer(pregunta) instanceof Map<?, ?>)) {
                throw new ConsultaException("La pregunta debe ser un objeto JSON.");
            }
        } catch (IllegalArgumentException e) {
            throw new ConsultaException("La pregunta no es JSON válido: " + e.getMessage(), e);
        }
    }

    private static String mensajeDe(Throwable e) {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    private static ThreadFactory fabricaDeHilos() {
        AtomicInteger contador = new AtomicInteger(1);
        return tarea -> {
            Thread t = new Thread(tarea, "consulta-" + contador.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
    }
}
