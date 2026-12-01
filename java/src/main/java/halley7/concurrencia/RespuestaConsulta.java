package halley7.concurrencia;

import java.util.List;
import java.util.Map;

/**
 * Respuesta que devuelve Prolog:
 * { "estado": "verdadero|falso|desconocido", "justificacion": "...", "evidencia": [...], "datos": {...} }
 *
 * @param json la respuesta tal como llegó (se guarda en MySQL sin cambiarla)
 */
public record RespuestaConsulta(String estado, String justificacion, List<Object> evidencia,
                                Object datos, String json) {

    private static final List<String> ESTADOS = List.of("verdadero", "falso", "desconocido");

    /** Interpreta el JSON de Prolog. Lanza ConsultaException si no tiene la forma esperada. */
    @SuppressWarnings("unchecked")
    public static RespuestaConsulta desdeJson(String json) throws ConsultaException {
        Object raiz;
        try {
            raiz = Json.leer(json);
        } catch (IllegalArgumentException e) {
            throw new ConsultaException("Prolog devolvió algo que no es JSON: " + e.getMessage(), e);
        }
        if (!(raiz instanceof Map<?, ?> mapa)) {
            throw new ConsultaException("La respuesta de Prolog no es un objeto JSON.");
        }
        Object estado = mapa.get("estado");
        if (!(estado instanceof String s) || !ESTADOS.contains(s)) {
            throw new ConsultaException("La respuesta de Prolog trae un estado inválido: " + estado);
        }
        Object justificacion = mapa.get("justificacion");
        Object evidencia = mapa.get("evidencia");
        return new RespuestaConsulta(
            s,
            justificacion instanceof String j ? j : "",
            evidencia instanceof List<?> l ? (List<Object>) l : List.of(),
            mapa.get("datos"),
            json);
    }

    /**
     * Huella para comparar dos respuestas: estado + evidencia + datos.
     * No incluye la justificación (es texto fijo que depende del estado) y
     * ordena las claves, así que el orden en que Prolog las escriba no importa.
     * Si dos respuestas tienen la misma huella, NO hay cambio relevante.
     */
    public String huella() {
        return Json.canonico(Map.of("estado", estado, "evidencia", evidencia,
                                    "datos", datos == null ? "null" : datos));
    }
}
