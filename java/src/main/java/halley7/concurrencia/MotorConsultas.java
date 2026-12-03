package halley7.concurrencia;

/**
 * Cualquier cosa capaz de responder una pregunta usando una versión de la evidencia.
 * La implementación real es MotorProlog; en las pruebas se usan motores falsos
 * para controlar el orden de los hilos de forma reproducible.
 */
public interface MotorConsultas {

    /**
     * @param version  versión de evidencia que debe usarse (y solo esa)
     * @param pregunta pregunta en JSON
     */
    RespuestaConsulta consultar(VersionEvidencia version, String pregunta) throws ConsultaException;
}
