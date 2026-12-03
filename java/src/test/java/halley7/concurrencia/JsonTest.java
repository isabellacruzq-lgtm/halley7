package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {

    @Test
    void leeObjetosArreglosYTipos() {
        Object r = Json.leer("{\"a\": 1, \"b\": [true, null, \"x\\n\\u00e1\"], \"c\": {\"d\": 2.5}}");
        Map<?, ?> m = (Map<?, ?>) r;
        assertEquals(1L, m.get("a"));
        assertEquals(List.of(true, "x\ná"), ((List<?>) m.get("b")).stream().filter(e -> e != null).toList());
        assertEquals(2.5, ((Map<?, ?>) m.get("c")).get("d"));
    }

    @Test
    void escribirYLeerDevuelveLoMismo() {
        String original = "{\"t\":\"a\\\"b\",\"l\":[1,2,{\"k\":false}]}";
        assertEquals(original, Json.escribir(Json.leer(original)));
    }

    @Test
    void canonicoNoDependeDelOrdenDeLasClaves() {
        assertEquals(Json.canonico(Json.leer("{\"a\":1,\"b\":2}")), Json.canonico(Json.leer("{\"b\":2,\"a\":1}")));
    }

    @Test
    void rechazaJsonInvalido() {
        assertThrows(IllegalArgumentException.class, () -> Json.leer("{\"a\":"));
        assertThrows(IllegalArgumentException.class, () -> Json.leer("{\"a\":1} basura"));
        assertThrows(IllegalArgumentException.class, () -> Json.leer("no es json"));
    }
}
