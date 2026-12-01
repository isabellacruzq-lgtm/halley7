package halley7.concurrencia;

import java.time.Instant;

/**
 * Una pregunta hecha por un investigador (fila de c4_consulta).
 *
 * @param numeroVersion versión de evidencia con la que se respondió (queda fija)
 * @param respuesta     null mientras no esté completada
 * @param error         mensaje si terminó en ERROR; null en otro caso
 */
public record Consulta(long id, int idInvestigador, String pregunta, Estado estado, int numeroVersion,
                       RespuestaConsulta respuesta, String error, boolean alertasActivas,
                       Instant fechaSolicitud, Instant fechaFin) {

    public enum Estado { PENDIENTE, EN_CURSO, COMPLETADA, ERROR }
}
