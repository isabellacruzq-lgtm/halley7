package halley7.concurrencia;

/** Error al responder una consulta (Prolog no respondió, respuesta inválida, tiempo agotado...). */
public class ConsultaException extends Exception {

    private static final long serialVersionUID = 1L;

    public ConsultaException(String mensaje) {
        super(mensaje);
    }

    public ConsultaException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
