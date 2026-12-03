package halley7.concurrencia;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Lector y escritor de JSON mínimo (sin librerías externas).
 *
 * Al leer, el JSON se convierte en objetos normales de Java:
 *   objeto -> Map<String,Object>   arreglo -> List<Object>   texto -> String
 *   número entero -> Long          número decimal -> Double
 *   true/false -> Boolean          null -> null
 *
 * Además ofrece una forma "canónica" (claves ordenadas) para poder comparar
 * dos respuestas sin que el orden de las claves cambie el resultado.
 */
public final class Json {

    private final String texto;
    private int pos = 0;

    private Json(String texto) {
        this.texto = texto;
    }

    /** Convierte un texto JSON en objetos Java. Lanza IllegalArgumentException si es inválido. */
    public static Object leer(String texto) {
        if (texto == null) {
            throw new IllegalArgumentException("JSON vacío");
        }
        Json lector = new Json(texto);
        lector.saltarEspacios();
        Object valor = lector.valor();
        lector.saltarEspacios();
        if (lector.pos != texto.length()) {
            throw lector.error("hay texto después del JSON");
        }
        return valor;
    }

    /** Convierte objetos Java a JSON compacto. */
    public static String escribir(Object valor) {
        StringBuilder sb = new StringBuilder();
        escribir(valor, sb, false);
        return sb.toString();
    }

    /** Igual que escribir(), pero con las claves de cada objeto ordenadas alfabéticamente. */
    public static String canonico(Object valor) {
        StringBuilder sb = new StringBuilder();
        escribir(valor, sb, true);
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Escritura
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void escribir(Object v, StringBuilder sb, boolean ordenar) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String s) {
            escribirTexto(s, sb);
        } else if (v instanceof Boolean || v instanceof Long || v instanceof Integer) {
            sb.append(v);
        } else if (v instanceof Double d) {
            if (d.isNaN() || d.isInfinite()) {
                throw new IllegalArgumentException("número no válido en JSON: " + d);
            }
            sb.append(d);
        } else if (v instanceof Map<?, ?> m) {
            Map<String, Object> mapa = ordenar ? new TreeMap<>((Map<String, Object>) m) : (Map<String, Object>) m;
            sb.append('{');
            boolean primero = true;
            for (Map.Entry<String, Object> e : mapa.entrySet()) {
                if (!primero) sb.append(',');
                primero = false;
                escribirTexto(e.getKey(), sb);
                sb.append(':');
                escribir(e.getValue(), sb, ordenar);
            }
            sb.append('}');
        } else if (v instanceof List<?> lista) {
            sb.append('[');
            for (int i = 0; i < lista.size(); i++) {
                if (i > 0) sb.append(',');
                escribir(lista.get(i), sb, ordenar);
            }
            sb.append(']');
        } else {
            throw new IllegalArgumentException("tipo no soportado en JSON: " + v.getClass());
        }
    }

    private static void escribirTexto(String s, StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    // ------------------------------------------------------------------
    // Lectura
    // ------------------------------------------------------------------

    private Object valor() {
        if (pos >= texto.length()) {
            throw error("el JSON terminó antes de tiempo");
        }
        char c = texto.charAt(pos);
        if (c == '{') return objeto();
        if (c == '[') return arreglo();
        if (c == '"') return cadena();
        if (texto.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
        if (texto.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
        if (texto.startsWith("null", pos)) { pos += 4; return null; }
        if (c == '-' || (c >= '0' && c <= '9')) return numero();
        throw error("carácter inesperado '" + c + "'");
    }

    private Map<String, Object> objeto() {
        Map<String, Object> mapa = new LinkedHashMap<>();
        pos++; // {
        saltarEspacios();
        if (consumir('}')) return mapa;
        do {
            saltarEspacios();
            if (pos >= texto.length() || texto.charAt(pos) != '"') {
                throw error("se esperaba el nombre de una clave");
            }
            String clave = cadena();
            saltarEspacios();
            if (!consumir(':')) throw error("se esperaba ':'");
            saltarEspacios();
            mapa.put(clave, valor());
            saltarEspacios();
        } while (consumir(','));
        if (!consumir('}')) throw error("se esperaba '}'");
        return mapa;
    }

    private List<Object> arreglo() {
        List<Object> lista = new ArrayList<>();
        pos++; // [
        saltarEspacios();
        if (consumir(']')) return lista;
        do {
            saltarEspacios();
            lista.add(valor());
            saltarEspacios();
        } while (consumir(','));
        if (!consumir(']')) throw error("se esperaba ']'");
        return lista;
    }

    private String cadena() {
        StringBuilder sb = new StringBuilder();
        pos++; // comilla inicial
        while (pos < texto.length()) {
            char c = texto.charAt(pos++);
            if (c == '"') return sb.toString();
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (pos >= texto.length()) break;
            char e = texto.charAt(pos++);
            switch (e) {
                case '"', '\\', '/' -> sb.append(e);
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'u' -> {
                    if (pos + 4 > texto.length()) throw error("secuencia \\u incompleta");
                    try {
                        sb.append((char) Integer.parseInt(texto.substring(pos, pos + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw error("secuencia \\u inválida");
                    }
                    pos += 4;
                }
                default -> throw error("escape inválido \\" + e);
            }
        }
        throw error("texto sin cerrar");
    }

    private Object numero() {
        int inicio = pos;
        if (texto.charAt(pos) == '-') pos++;
        boolean decimal = false;
        while (pos < texto.length()) {
            char c = texto.charAt(pos);
            if (c >= '0' && c <= '9') {
                pos++;
            } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
                decimal = true;
                pos++;
            } else {
                break;
            }
        }
        String t = texto.substring(inicio, pos);
        try {
            return decimal ? (Object) Double.valueOf(t) : (Object) Long.valueOf(t);
        } catch (NumberFormatException ex) {
            throw error("número inválido '" + t + "'");
        }
    }

    private boolean consumir(char esperado) {
        if (pos < texto.length() && texto.charAt(pos) == esperado) {
            pos++;
            return true;
        }
        return false;
    }

    private void saltarEspacios() {
        while (pos < texto.length() && Character.isWhitespace(texto.charAt(pos))) {
            pos++;
        }
    }

    private IllegalArgumentException error(String motivo) {
        return new IllegalArgumentException("JSON inválido en la posición " + pos + ": " + motivo);
    }
}
