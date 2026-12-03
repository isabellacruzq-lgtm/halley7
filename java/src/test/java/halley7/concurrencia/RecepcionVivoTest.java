package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pruebas del servidor con HTTP real y Haskell real (necesita runghc). No usan MySQL. */
class RecepcionVivoTest {

    @TempDir
    Path temp;

    private final HttpClient http = HttpClient.newHttpClient();

    private static String tarjeta(String id) {
        return "{\"id\":\"" + id + "\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:03.123Z\","
            + "\"tipo\":\"tarjeta\",\"tarjeta\":\"IV-07\",\"puerta\":\"P4\",\"modulo\":\"LAB-B\","
            + "\"modulo_destino\":\"GEN\",\"resultado\":\"OK\"}";
    }

    private static String temperatura(String id) {
        return "{\"id\":\"" + id + "\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:07.001Z\","
            + "\"tipo\":\"temperatura\",\"modulo\":\"ALM\",\"valor\":21.5,\"unidad\":\"C\"}";
    }

    private Path copiaDeDatos() throws IOException {
        Path copia = temp.resolve("datos");
        Files.createDirectories(copia);
        try (Stream<Path> archivos = Files.list(Rutas.datos())) {
            for (Path a : archivos.toList()) {
                Files.copy(a, copia.resolve(a.getFileName()));
            }
        }
        return copia;
    }

    private HttpResponse<String> enviar(RecepcionVivo r, String cuerpo) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + r.puerto() + "/api/evidencia"))
            .POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void recibeDeduplicaRechazaYPublicaVersionNueva() throws Exception {
        Path datos = copiaDeDatos();
        Path vivo = temp.resolve("vivo/en-vivo.jsonl");
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        EjecutorHaskell haskell = new EjecutorHaskell("runghc", Rutas.haskell(), datos, Duration.ofSeconds(120), vivo);
        ActualizadorEvidencia act = new ActualizadorEvidencia(haskell, gestor);
        assertEquals(1, act.actualizar().version().numero());
        String hashOriginal = gestor.actual().hashSha256();
        String originalDatos = Files.readString(datos.resolve("tarjetas.csv"), StandardCharsets.UTF_8);

        try (RecepcionVivo r = new RecepcionVivo(vivo, act, 0)) {
            r.iniciar();

            HttpResponse<String> a = enviar(r, tarjeta("id-1"));
            assertEquals(201, a.statusCode());
            assertEquals("{\"aceptado\":true,\"id\":\"id-1\"}", a.body());
            // ya está en disco cuando se recibió la respuesta
            assertEquals(1, Files.readAllLines(vivo).size());

            HttpResponse<String> repetida = enviar(r, tarjeta("id-1"));
            assertEquals(200, repetida.statusCode());
            assertTrue(repetida.body().contains("\"duplicado\":true"));
            assertEquals(1, Files.readAllLines(vivo).size());

            assertEquals(201, enviar(r, temperatura("id-2")).statusCode());
            assertEquals(400, enviar(r, "esto no es json").statusCode());
            assertEquals(400, enviar(r, "{\"id\":\"x\",\"origen\":\"OTRO\",\"tipo\":\"tarjeta\",\"fecha_hora\":\"2026-12-02T20:15:07Z\"}").statusCode());
            assertEquals(400, enviar(r, "{\"id\":\"x\",\"origen\":\"SIMULADA_EN_VIVO\",\"tipo\":\"misterio\",\"fecha_hora\":\"2026-12-02T20:15:07Z\"}").statusCode());
            assertEquals(2, Files.readAllLines(vivo).size());

            assertTrue(r.esperarActualizaciones(120_000), "Haskell debía terminar de integrar");
        }

        // la evidencia nueva nació como versión aparte y la primera quedó intacta
        assertTrue(gestor.actual().numero() >= 2);
        assertEquals(hashOriginal, gestor.todas().get(0).hashSha256());
        String json = Files.readString(gestor.actual().archivo(), StandardCharsets.UTF_8);
        assertTrue(json.contains("en_vivo"));
        assertTrue(json.contains("21.5"));
        assertEquals(originalDatos, Files.readString(datos.resolve("tarjetas.csv"), StandardCharsets.UTF_8));
    }

    @Test
    void despuesDeReiniciarSigueReconociendoLasRepetidas() throws Exception {
        Path vivo = temp.resolve("en-vivo.jsonl");
        Files.writeString(vivo, tarjeta("id-9") + "\n", StandardCharsets.UTF_8);
        EjecutorHaskell haskell = new EjecutorHaskell("runghc", Rutas.haskell(), Rutas.datos(), Duration.ofSeconds(120), vivo);
        ActualizadorEvidencia act = new ActualizadorEvidencia(haskell, new GestorEvidencia(temp.resolve("versiones")));
        try (RecepcionVivo r = new RecepcionVivo(vivo, act, 0)) {
            r.iniciar();
            HttpResponse<String> resp = enviar(r, tarjeta("id-9"));
            assertEquals(200, resp.statusCode());
            assertTrue(resp.body().contains("duplicado"));
            assertEquals(1, Files.readAllLines(vivo).size());
        }
    }
}
