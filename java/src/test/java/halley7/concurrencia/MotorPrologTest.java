package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Comunicación REAL con Prolog (requiere SWI-Prolog instalado: comando "swipl"). */
class MotorPrologTest {

    @TempDir
    Path temp;

    GestorEvidencia gestor;
    VersionEvidencia v1;
    MotorProlog motor;

    @BeforeEach
    void preparar() throws IOException {
        gestor = new GestorEvidencia(temp.resolve("versiones"));
        v1 = gestor.publicar(Rutas.ejemploEvidencia());
        motor = new MotorProlog("swipl", Rutas.prolog(), Rutas.datos(), Duration.ofSeconds(30), gestor);
    }

    @Test
    void prologRespondeUnaPreguntaDeUbicacion() throws Exception {
        RespuestaConsulta r = motor.consultar(v1,
            "{\"tipo\":\"ubicacion\",\"persona\":\"IV-07\",\"modulo\":\"GEN\",\"hora\":\"2041-06-14T01:20:33Z\"}");
        assertEquals("verdadero", r.estado());
        assertTrue(r.evidencia().size() > 0, "debe traer evidencia que sostiene la respuesta");
        assertTrue(r.json().contains("\"estado\""));
    }

    @Test
    void prologDevuelveDesconocidoCuandoNoHayEvidencia() throws Exception {
        RespuestaConsulta r = motor.consultar(v1,
            "{\"tipo\":\"ubicacion\",\"persona\":\"IV-07\",\"modulo\":\"COM\",\"hora\":\"2041-06-14T01:30:00Z\"}");
        assertTrue(java.util.List.of("falso", "desconocido").contains(r.estado()));
    }

    @Test
    void dosEjecucionesIgualesDanLaMismaHuella() throws Exception {
        String pregunta = "{\"tipo\":\"energia\",\"modulo\":\"COM\",\"hora\":\"2041-06-14T02:00:00Z\"}";
        assertEquals(motor.consultar(v1, pregunta).huella(), motor.consultar(v1, pregunta).huella());
    }

    @Test
    void unaVersionModificadaNoSeUsa() throws Exception {
        v1.archivo().toFile().setWritable(true);
        Files.writeString(v1.archivo(), "{\"ok\":true}");
        ConsultaException e = assertThrows(ConsultaException.class,
            () -> motor.consultar(v1, "{\"tipo\":\"energia\",\"modulo\":\"COM\",\"hora\":\"2041-06-14T02:00:00Z\"}"));
        assertTrue(e.getMessage().contains("modificada"));
    }

    @Test
    void comandoInexistenteDaUnErrorClaro() {
        MotorProlog malo = new MotorProlog("comando-que-no-existe", Rutas.prolog(), Rutas.datos(),
                                           Duration.ofSeconds(5), gestor);
        assertThrows(ConsultaException.class, () -> malo.consultar(v1, "{\"tipo\":\"energia\"}"));
    }

    @Test
    void tiempoMaximoCortaLaEjecucion() {
        MotorProlog impaciente = new MotorProlog("swipl", Rutas.prolog(), Rutas.datos(), Duration.ofMillis(1), gestor);
        ConsultaException e = assertThrows(ConsultaException.class,
            () -> impaciente.consultar(v1, "{\"tipo\":\"energia\",\"modulo\":\"COM\",\"hora\":\"2041-06-14T02:00:00Z\"}"));
        assertTrue(e.getMessage().contains("tiempo"));
    }
}
