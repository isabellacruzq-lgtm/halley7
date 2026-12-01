package halley7.concurrencia;

import java.time.Instant;

/** Aviso a un investigador: la respuesta a una de sus preguntas cambió con una versión nueva. */
public record Alerta(long id, long idConsulta, int idInvestigador, int versionAnterior, int versionNueva,
                     String mensaje, String respuestaNuevaJson, Estado estado,
                     Instant fechaCreacion, Instant fechaEntrega) {

    public enum Estado { PENDIENTE, ENTREGADA }
}
