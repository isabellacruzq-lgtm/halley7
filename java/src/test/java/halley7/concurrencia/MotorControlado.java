package halley7.concurrencia;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Motor FALSO para las pruebas de concurrencia: permite controlar exactamente
 * cuándo entra y cuándo sale cada consulta (con CountDownLatch, sin depender de
 * Thread.sleep) y comprobar qué archivo de evidencia leyó cada una.
 *
 * Responde según el campo "n" del salida.json que recibe:
 *   n = 1       -> "desconocido"
 *   n = 2 o 3   -> "verdadero"
 *   n >= 4      -> "falso"
 */
final class MotorControlado implements MotorConsultas {

    /** Qué versión vio cada llamada y qué número "n" leyó DENTRO del archivo. */
    record Llamada(int version, long nLeido, String pregunta) { }

    final ConcurrentLinkedQueue<Llamada> llamadas = new ConcurrentLinkedQueue<>();

    /** Se cuenta cada vez que una llamada llega al motor. */
    volatile CountDownLatch entradas = new CountDownLatch(0);
    /** Las llamadas que cumplan esta condición esperan hasta que se libere este latch. */
    volatile Predicate<Llamada> debeEsperar = l -> false;
    final CountDownLatch liberar = new CountDownLatch(1);
    /** Si es true, cada llamada espera a que haya N hilos dentro a la vez (prueba de simultaneidad). */
    volatile CountDownLatch encuentro = null;

    @Override
    public RespuestaConsulta consultar(VersionEvidencia version, String pregunta) throws ConsultaException {
        entradas.countDown();
        CountDownLatch punto = encuentro;
        try {
            if (punto != null) {
                punto.countDown();
                if (!punto.await(10, TimeUnit.SECONDS)) {
                    throw new ConsultaException("Las consultas NO se ejecutaron al mismo tiempo");
                }
            }
            Llamada previa = new Llamada(version.numero(), -1, pregunta);
            if (debeEsperar.test(previa) && !liberar.await(10, TimeUnit.SECONDS)) {
                throw new ConsultaException("Nadie liberó la consulta a tiempo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConsultaException("interrumpida", e);
        }
        // Se lee el archivo DESPUÉS de esperar: si la versión no fuera inmutable, aquí se vería el cambio.
        long n = leerN(version);
        llamadas.add(new Llamada(version.numero(), n, pregunta));

        Object pedido = Json.leer(pregunta);
        if (pedido instanceof Map<?, ?> m) {
            if (Boolean.TRUE.equals(m.get("falla"))) throw new ConsultaException("Prolog falló a propósito");
            if (Boolean.TRUE.equals(m.get("explota"))) throw new IllegalStateException("error inesperado a propósito");
        }
        String estado = n <= 1 ? "desconocido" : (n <= 3 ? "verdadero" : "falso");
        String json = "{\"estado\":\"" + estado + "\",\"justificacion\":\"respuesta falsa de prueba\","
                    + "\"evidencia\":[{\"fuente\":\"x\",\"registro\":" + 1 + "}],\"datos\":{}}";
        return RespuestaConsulta.desdeJson(json);
    }

    private static long leerN(VersionEvidencia v) throws ConsultaException {
        try {
            Map<?, ?> mapa = (Map<?, ?>) Json.leer(Files.readString(v.archivo(), StandardCharsets.UTF_8));
            return (Long) mapa.get("n");
        } catch (IOException e) {
            throw new ConsultaException("No pude leer " + v.archivo(), e);
        }
    }
}
