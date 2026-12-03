package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Prueba de punta a punta con el Prolog REAL, la evidencia REAL de Haskell
 * (haskell/ejemplo-salida.json) y MySQL.
 *
 * Versión 1 = la evidencia SIN el pase de tarjeta E008 (todavía no había llegado).
 * Versión 2 = la evidencia completa.
 */
class IntegracionPrologTest {

    static final long ESPERA = 60;
    static final String PREGUNTA_E008 =
        "{\"tipo\":\"ubicacion\",\"persona\":\"IV-07\",\"modulo\":\"GEN\",\"hora\":\"2041-06-14T01:20:33Z\"}";

    @TempDir
    Path temp;

    GestorEvidencia gestor;
    ServicioConsultas servicio;
    ServicioAlertas alertas;
    Investigador ana;
    Investigador beto;
    Path completa;

    @BeforeEach
    void preparar() throws Exception {
        BDPrueba.preparar();
        gestor = new GestorEvidencia(temp.resolve("versiones"));
        MotorProlog prolog = new MotorProlog("swipl", Rutas.prolog(), Rutas.datos(), Duration.ofSeconds(60), gestor);
        ConsultaRepository consultas = new ConsultaRepository(BDPrueba.conexiones());
        servicio = new ServicioConsultas(gestor, prolog, consultas, 4);
        alertas = new ServicioAlertas(prolog, consultas, new AlertaRepository(BDPrueba.conexiones()), 2);
        ana = BDPrueba.nuevoInvestigador("ana");
        beto = BDPrueba.nuevoInvestigador("beto");
        completa = Rutas.ejemploEvidencia();
        gestor.publicar(sinEventos("v1.json", "E008")); // versión 1: aún no llegó E008
    }

    @AfterEach
    void cerrar() {
        servicio.close();
        alertas.close();
    }

    /** Copia de la evidencia sin los eventos indicados (simula evidencia que aún no ha llegado). */
    @SuppressWarnings("unchecked")
    Path sinEventos(String nombre, String... ids) throws IOException {
        Map<String, Object> raiz = (Map<String, Object>) Json.leer(Files.readString(completa, StandardCharsets.UTF_8));
        List<Object> linea = new ArrayList<>((List<Object>) raiz.get("linea_tiempo"));
        linea.removeIf(e -> List.of(ids).contains(((Map<?, ?>) e).get("id")));
        raiz.put("linea_tiempo", linea);
        Path p = temp.resolve(nombre);
        Files.writeString(p, Json.escribir(raiz), StandardCharsets.UTF_8);
        return p;
    }

    @Test
    void dosInvestigadoresPreguntanLoMismoConPrologRealYObtienenLoMismo() throws Exception {
        CompletableFuture<Consulta> a = servicio.consultar(ana, PREGUNTA_E008, false);
        CompletableFuture<Consulta> b = servicio.consultar(beto, PREGUNTA_E008, false);
        Consulta ca = a.get(ESPERA, TimeUnit.SECONDS);
        Consulta cb = b.get(ESPERA, TimeUnit.SECONDS);

        assertEquals(Consulta.Estado.COMPLETADA, ca.estado(), ca.error());
        assertEquals(Consulta.Estado.COMPLETADA, cb.estado(), cb.error());
        assertEquals(1, ca.numeroVersion());
        assertEquals("desconocido", ca.respuesta().estado());   // con la versión 1 todavía no se sabe
        assertEquals(ca.respuesta().huella(), cb.respuesta().huella());
    }

    @Test
    void llegaEvidenciaDuranteLaConsultaYSeGeneraUnaAlertaUnica() throws Exception {
        Consulta antes = servicio.consultar(ana, PREGUNTA_E008, true).get(ESPERA, TimeUnit.SECONDS);
        assertEquals("desconocido", antes.respuesta().estado());

        // Se lanzan consultas y, sin esperar, llega la evidencia completa (versión 2).
        CompletableFuture<Consulta> enCurso = servicio.consultar(beto, PREGUNTA_E008, false);
        VersionEvidencia v2 = gestor.publicar(completa);
        Consulta aislada = enCurso.get(ESPERA, TimeUnit.SECONDS);
        assertEquals(1, aislada.numeroVersion());                      // la consulta anterior conservó la versión 1
        assertEquals("desconocido", aislada.respuesta().estado());

        Consulta despues = servicio.consultar(beto, PREGUNTA_E008, false).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(2, despues.numeroVersion());                      // las posteriores usan la 2
        assertEquals("verdadero", despues.respuesta().estado());

        List<Alerta> nuevas = alertas.reevaluar(v2).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(1, nuevas.size());
        assertTrue(nuevas.get(0).mensaje().contains("verdadero"));
        assertEquals(0, alertas.reevaluar(v2).get(ESPERA, TimeUnit.SECONDS).size()); // sin duplicados
    }

    @Test
    void evidenciaQueNoTieneQueVerConLaPreguntaNoGeneraAlerta() throws Exception {
        servicio.consultar(ana, PREGUNTA_E008, true).get(ESPERA, TimeUnit.SECONDS);
        // La versión 2 solo añade lecturas de temperatura: no relacionadas con IV-07 en GEN.
        List<String> temperaturas = new ArrayList<>();
        Object raiz = Json.leer(Files.readString(completa, StandardCharsets.UTF_8));
        for (Object e : (List<?>) ((Map<?, ?>) raiz).get("linea_tiempo")) {
            Map<?, ?> m = (Map<?, ?>) e;
            if ("TEMPERATURA".equals(m.get("tipo"))) temperaturas.add((String) m.get("id"));
        }
        // v2 = v1 pero quitando temperaturas (contenido distinto, respuesta igual)
        VersionEvidencia v2 = gestor.publicar(sinEventos("v2.json", concat("E008", temperaturas)));
        assertEquals(0, alertas.reevaluar(v2).get(ESPERA, TimeUnit.SECONDS).size());
    }

    private static String[] concat(String primero, List<String> resto) {
        List<String> todos = new ArrayList<>(resto);
        todos.add(0, primero);
        return todos.toArray(new String[0]);
    }
}
