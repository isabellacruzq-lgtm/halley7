package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Pruebas de robustez de la recepción en vivo (HTTP real; Haskell real salvo donde se indica). */
class RobustezVivoTest {

    @TempDir
    Path temp;

    private final HttpClient http = HttpClient.newHttpClient();

    private static String lectura(String id) {
        return "{\"id\":\"" + id + "\",\"origen\":\"SIMULADA_EN_VIVO\",\"fecha_hora\":\"2026-12-02T20:15:07.001Z\","
            + "\"tipo\":\"presencia\",\"modulo\":\"GEN\",\"valor\":3}";
    }

    private HttpResponse<String> enviar(RecepcionVivo r, String metodo, String cuerpo) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + r.puerto() + "/api/evidencia"))
            .method(metodo, HttpRequest.BodyPublishers.ofString(cuerpo)).build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void rafagaConcurrenteConIdsRepetidosGuardaCadaLecturaUnaVezYAgrupaLasActualizaciones() throws Exception {
        Path vivo = temp.resolve("en-vivo.jsonl");
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        ActualizadorEvidencia act = new ActualizadorEvidencia(
            new EjecutorHaskell("runghc", Rutas.haskell(), Rutas.datos(), Duration.ofSeconds(120), vivo), gestor);
        act.actualizar();
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try (RecepcionVivo r = new RecepcionVivo(vivo, act, 0)) {
            r.iniciar();
            List<CompletableFuture<Integer>> envios = new ArrayList<>();
            // 200 envíos con solo 50 ids distintos: cada id llega 4 veces, a la vez.
            for (int i = 0; i < 200; i++) {
                String id = "rafaga-" + (i % 50);
                envios.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        return enviar(r, "POST", lectura(id)).statusCode();
                    } catch (Exception e) {
                        return -1;
                    }
                }, pool));
            }
            int nuevas = 0;
            int repetidas = 0;
            for (CompletableFuture<Integer> f : envios) {
                int codigo = f.get();
                if (codigo == 201) nuevas++;
                else if (codigo == 200) repetidas++;
            }
            assertEquals(50, nuevas, "cada id nuevo se acepta una sola vez");
            assertEquals(150, repetidas);
            assertEquals(50, Files.readAllLines(vivo).size(), "una línea por lectura, sin duplicar ni mezclar");
            assertTrue(r.esperarActualizaciones(180_000));
        } finally {
            pool.shutdownNow();
        }
        // 50 lecturas nuevas no producen 50 versiones: Haskell se ejecutó pocas veces.
        assertTrue(gestor.todas().size() < 25, "versiones: " + gestor.todas().size());
        assertTrue(Files.readString(gestor.actual().archivo(), StandardCharsets.UTF_8).contains("en_vivo"));
    }

    @Test
    void siHaskellFallaLaLecturaIgualQuedaGuardadaYLaVersionActualNoCambia() throws Exception {
        Path vivo = temp.resolve("en-vivo.jsonl");
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        ActualizadorEvidencia buena = new ActualizadorEvidencia(
            new EjecutorHaskell("runghc", Rutas.haskell(), Rutas.datos(), Duration.ofSeconds(120)), gestor);
        buena.actualizar();
        String hash = gestor.actual().hashSha256();
        // Un "Haskell" que no existe: la integración siempre falla.
        ActualizadorEvidencia rota = new ActualizadorEvidencia(
            new EjecutorHaskell("comando-que-no-existe", Rutas.haskell(), Rutas.datos(), Duration.ofSeconds(5), vivo), gestor);
        try (RecepcionVivo r = new RecepcionVivo(vivo, rota, 0)) {
            r.iniciar();
            assertEquals(201, enviar(r, "POST", lectura("sobrevive-1")).statusCode());
            assertTrue(r.esperarActualizaciones(30_000));
            assertEquals(201, enviar(r, "POST", lectura("sobrevive-2")).statusCode(), "el servidor sigue atendiendo");
        }
        assertEquals(2, Files.readAllLines(vivo).size(), "nada se pierde aunque Haskell falle");
        assertEquals(1, gestor.todas().size());
        assertEquals(hash, gestor.actual().hashSha256());
    }

    @Test
    void entradasMalasSeRechazanSinRomperElServidor() throws Exception {
        Path vivo = temp.resolve("en-vivo.jsonl");
        ActualizadorEvidencia act = new ActualizadorEvidencia(
            new EjecutorHaskell("comando-que-no-existe", Rutas.haskell(), Rutas.datos(), Duration.ofSeconds(5), vivo),
            new GestorEvidencia(temp.resolve("versiones")));
        try (RecepcionVivo r = new RecepcionVivo(vivo, act, 0)) {
            r.iniciar();
            assertEquals(405, enviar(r, "GET", "").statusCode());
            assertEquals(400, enviar(r, "POST", "").statusCode());
            assertEquals(400, enviar(r, "POST", "[1,2,3]").statusCode());
            assertEquals(400, enviar(r, "POST", "{\"id\":\"x\"").statusCode());
            assertEquals(400, enviar(r, "POST", lectura("   ")).statusCode());
            assertEquals(413, enviar(r, "POST", "x".repeat(70_000)).statusCode());
            // después de todo eso, una lectura buena todavía entra
            assertEquals(201, enviar(r, "POST", lectura("buena")).statusCode());
            assertEquals(1, Files.readAllLines(vivo).size());
            assertTrue(r.resumen().contains("1 nuevas"));
        }
    }

    @Test
    void lineasDanadasEnElArchivoNoImpidenArrancarNiIntegrar() throws Exception {
        Path vivo = temp.resolve("en-vivo.jsonl");
        Files.writeString(vivo, "basura {{{\n" + lectura("ok-1") + "\n\n{\"id\":5}\n", StandardCharsets.UTF_8);
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        ActualizadorEvidencia act = new ActualizadorEvidencia(
            new EjecutorHaskell("runghc", Rutas.haskell(), Rutas.datos(), Duration.ofSeconds(120), vivo), gestor);
        try (RecepcionVivo r = new RecepcionVivo(vivo, act, 0)) {
            r.iniciar();
            assertEquals(200, enviar(r, "POST", lectura("ok-1")).statusCode(), "la buena ya estaba guardada");
            assertEquals(201, enviar(r, "POST", lectura("ok-2")).statusCode());
            assertTrue(r.esperarActualizaciones(120_000));
        }
        assertTrue(Files.readString(gestor.actual().archivo(), StandardCharsets.UTF_8).contains("CORRUPTO"),
            "Haskell reporta las líneas dañadas como problemas en vez de fallar");
    }
}
