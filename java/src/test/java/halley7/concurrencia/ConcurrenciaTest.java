package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Pruebas de concurrencia, versiones, registro y alertas con un motor FALSO
 * (MotorControlado) para controlar el orden de los hilos de forma reproducible.
 * Usan MySQL real (base de pruebas halley7_test_c4).
 */
class ConcurrenciaTest {

    static final String PREGUNTA = "{\"tipo\":\"ubicacion\",\"persona\":\"IV-07\"}";
    static final long ESPERA = 15; // segundos máximos de espera en las pruebas

    @TempDir
    Path temp;

    GestorEvidencia gestor;
    MotorControlado motor;
    ConsultaRepository consultas;
    AlertaRepository alertas;
    ServicioConsultas servicio;
    ServicioAlertas servicioAlertas;
    Investigador ana;
    Investigador beto;
    int contadorArchivos = 0;

    @BeforeEach
    void preparar() throws Exception {
        BDPrueba.preparar();
        gestor = new GestorEvidencia(temp.resolve("versiones"));
        motor = new MotorControlado();
        consultas = new ConsultaRepository(BDPrueba.conexiones());
        alertas = new AlertaRepository(BDPrueba.conexiones());
        servicio = new ServicioConsultas(gestor, motor, consultas, 4);
        servicioAlertas = new ServicioAlertas(motor, consultas, alertas, 2);
        ana = BDPrueba.nuevoInvestigador("ana");
        beto = BDPrueba.nuevoInvestigador("beto");
        publicar(1); // versión 1 de la evidencia
    }

    @AfterEach
    void cerrar() {
        motor.liberar.countDown();
        servicio.close();
        servicioAlertas.close();
    }

    /** Publica una versión cuyo contenido lleva el número n (el motor falso responde según n). */
    VersionEvidencia publicar(int n) throws IOException {
        Path p = temp.resolve("evidencia" + (contadorArchivos++) + ".json");
        Files.writeString(p, "{\"ok\":true,\"n\":" + n + "}", StandardCharsets.UTF_8);
        return gestor.publicar(p);
    }

    // ---- 1, 2, 3: simultaneidad y consistencia -------------------------------------

    @Test
    void dosInvestigadoresConsultanAlMismoTiempo() throws Exception {
        // Cada consulta espera DENTRO del motor a que la otra también esté dentro.
        // Si se ejecutaran una tras otra, la primera nunca vería a la segunda y fallaría.
        motor.encuentro = new CountDownLatch(2);

        CompletableFuture<Consulta> deAna = servicio.consultar(ana, PREGUNTA, false);
        CompletableFuture<Consulta> deBeto = servicio.consultar(beto, "{\"tipo\":\"energia\",\"modulo\":\"COM\"}", false);

        assertEquals(Consulta.Estado.COMPLETADA, deAna.get(ESPERA, TimeUnit.SECONDS).estado());
        assertEquals(Consulta.Estado.COMPLETADA, deBeto.get(ESPERA, TimeUnit.SECONDS).estado());
    }

    @Test
    void mismaPreguntaYMismaVersionDanRespuestasConsistentes() throws Exception {
        motor.encuentro = new CountDownLatch(2); // además se ejecutan a la vez

        CompletableFuture<Consulta> a = servicio.consultar(ana, PREGUNTA, false);
        CompletableFuture<Consulta> b = servicio.consultar(beto, PREGUNTA, false);
        Consulta ca = a.get(ESPERA, TimeUnit.SECONDS);
        Consulta cb = b.get(ESPERA, TimeUnit.SECONDS);

        assertEquals(1, ca.numeroVersion());
        assertEquals(ca.numeroVersion(), cb.numeroVersion());
        assertEquals(ca.respuesta().huella(), cb.respuesta().huella());
        assertEquals(ca.respuesta().estado(), cb.respuesta().estado());
    }

    // ---- 4, 5, 6: evidencia nueva mientras una consulta está en ejecución ----------

    @Test
    void laEvidenciaNuevaNoAfectaALaConsultaEnCursoYSiALasPosteriores() throws Exception {
        motor.debeEsperar = llamada -> llamada.version() == 1;   // las consultas con la versión 1 se detienen dentro del motor
        motor.entradas = new CountDownLatch(1);

        CompletableFuture<Consulta> enCurso = servicio.consultar(ana, PREGUNTA, false);
        assertTrue(motor.entradas.await(ESPERA, TimeUnit.SECONDS), "la consulta debía estar dentro del motor");

        // Mientras la consulta 1 está dentro del motor, llega evidencia nueva: versión 2.
        VersionEvidencia v2 = publicar(2);
        assertEquals(2, v2.numero());
        assertFalse(enCurso.isDone(), "la consulta sigue en ejecución");

        // Una consulta NUEVA ya usa la versión 2 (y no se detiene: el motor solo frena la versión 1).
        Consulta nueva = servicio.consultar(beto, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(2, nueva.numeroVersion());
        assertEquals("verdadero", nueva.respuesta().estado());

        // Se deja terminar la consulta antigua: sigue usando la versión 1.
        motor.liberar.countDown();
        Consulta antigua = enCurso.get(ESPERA, TimeUnit.SECONDS);
        assertEquals(1, antigua.numeroVersion());
        assertEquals("desconocido", antigua.respuesta().estado());
        // El motor leyó el archivo DESPUÉS de que existiera la versión 2 y aun así vio el contenido de la 1.
        long nLeido = motor.llamadas.stream().filter(l -> l.version() == 1).findFirst().orElseThrow().nLeido();
        assertEquals(1L, nLeido);
    }

    // ---- 7, 12: registro de investigadores y persistencia --------------------------

    @Test
    void registraQuienHizoCadaConsultaYSePuedeRecuperar() throws Exception {
        Consulta deAna = servicio.consultar(ana, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);
        Consulta deAna2 = servicio.consultar(ana, "{\"tipo\":\"energia\"}", false).get(ESPERA, TimeUnit.SECONDS);
        Consulta deBeto = servicio.consultar(beto, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);

        // Se lee con repositorios NUEVOS (como si el programa se hubiera reiniciado).
        ConsultaRepository otroRepo = new ConsultaRepository(BDPrueba.conexiones());
        List<Consulta> deAnaGuardadas = otroRepo.listarPorInvestigador(ana.id());
        List<Consulta> deBetoGuardadas = otroRepo.listarPorInvestigador(beto.id());

        assertEquals(List.of(deAna.id(), deAna2.id()), deAnaGuardadas.stream().map(Consulta::id).toList());
        assertEquals(List.of(deBeto.id()), deBetoGuardadas.stream().map(Consulta::id).toList());

        Consulta c = otroRepo.buscar(deAna.id()).orElseThrow();
        assertEquals(PREGUNTA, c.pregunta());                       // la pregunta
        assertEquals("desconocido", c.respuesta().estado());        // la respuesta
        assertEquals(Consulta.Estado.COMPLETADA, c.estado());       // el estado
        assertEquals(1, c.numeroVersion());                         // la versión de evidencia usada
        assertNotNull(c.fechaSolicitud());                          // la fecha
        assertNotNull(c.fechaFin());
        assertEquals(ana.id(), c.idInvestigador());
        assertEquals(c.respuesta().json(), deAna.respuesta().json()); // respuesta idéntica a la entregada
    }

    @Test
    void elHistorialDelServicioDevuelveLasConsultasAnteriores() throws Exception {
        servicio.consultar(ana, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);
        servicio.consultar(ana, "{\"tipo\":\"energia\"}", false).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(2, servicio.historial(ana).size());
        assertEquals(0, servicio.historial(beto).size());
    }

    // ---- 10: errores aislados ------------------------------------------------------

    @Test
    void unErrorEnUnaConsultaNoDetieneALasDemas() throws Exception {
        motor.encuentro = null;
        CompletableFuture<Consulta> falla = servicio.consultar(ana, "{\"falla\":true}", false);
        CompletableFuture<Consulta> explota = servicio.consultar(ana, "{\"explota\":true}", false);
        CompletableFuture<Consulta> invalida = servicio.consultar(ana, "esto no es json", false);
        CompletableFuture<Consulta> buena = servicio.consultar(beto, PREGUNTA, false);

        Consulta cFalla = falla.get(ESPERA, TimeUnit.SECONDS);
        assertEquals(Consulta.Estado.ERROR, cFalla.estado());
        assertTrue(cFalla.error().contains("a propósito"));
        assertEquals(Consulta.Estado.ERROR, explota.get(ESPERA, TimeUnit.SECONDS).estado());
        assertEquals(Consulta.Estado.ERROR, invalida.get(ESPERA, TimeUnit.SECONDS).estado());
        assertEquals(Consulta.Estado.COMPLETADA, buena.get(ESPERA, TimeUnit.SECONDS).estado());

        // El servicio sigue funcionando después de los errores, y los errores quedaron guardados.
        assertEquals(Consulta.Estado.COMPLETADA, servicio.consultar(ana, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS).estado());
        assertEquals(Consulta.Estado.ERROR, consultas.buscar(cFalla.id()).orElseThrow().estado());
    }

    // ---- 8: no bloquear el sistema -------------------------------------------------

    @Test
    void unaConsultaLentaNoBloqueaALasDemas() throws Exception {
        motor.debeEsperar = llamada -> llamada.pregunta().contains("lenta");
        motor.entradas = new CountDownLatch(1);

        CompletableFuture<Consulta> lenta = servicio.consultar(ana, "{\"lenta\":true}", false);
        assertTrue(motor.entradas.await(ESPERA, TimeUnit.SECONDS));

        // La lenta está detenida dentro del motor; otra consulta se completa igualmente.
        Consulta rapida = servicio.consultar(beto, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(Consulta.Estado.COMPLETADA, rapida.estado());
        assertFalse(lenta.isDone());

        motor.liberar.countDown();
        assertEquals(Consulta.Estado.COMPLETADA, lenta.get(ESPERA, TimeUnit.SECONDS).estado());
    }

    // ---- 7 (alertas), 8, 9: alertas -------------------------------------------------

    @Test
    void generaAlertaSoloCuandoLaRespuestaCambiaYNuncaLaDuplica() throws Exception {
        Consulta c = servicio.consultar(ana, PREGUNTA, true).get(ESPERA, TimeUnit.SECONDS);
        assertEquals("desconocido", c.respuesta().estado());

        // v2: la respuesta cambia (desconocido -> verdadero) => 1 alerta
        VersionEvidencia v2 = publicar(2);
        List<Alerta> nuevas = servicioAlertas.reevaluar(v2).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(1, nuevas.size());
        Alerta a = nuevas.get(0);
        assertEquals(c.id(), a.idConsulta());
        assertEquals(ana.id(), a.idInvestigador());
        assertEquals(1, a.versionAnterior());
        assertEquals(2, a.versionNueva());
        assertEquals(Alerta.Estado.PENDIENTE, a.estado());
        assertTrue(a.mensaje().contains("desconocido") && a.mensaje().contains("verdadero"), a.mensaje());

        // Reevaluar la MISMA versión otra vez: no se duplica.
        assertEquals(0, servicioAlertas.reevaluar(v2).get(ESPERA, TimeUnit.SECONDS).size());

        // v3: llega evidencia pero la respuesta es la misma => sin alerta
        VersionEvidencia v3 = publicar(3);
        assertEquals(0, servicioAlertas.reevaluar(v3).get(ESPERA, TimeUnit.SECONDS).size());

        // v4: cambia otra vez (verdadero -> falso) => nueva alerta, comparada con la versión 2
        VersionEvidencia v4 = publicar(4);
        List<Alerta> otras = servicioAlertas.reevaluar(v4).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(1, otras.size());
        assertEquals(2, otras.get(0).versionAnterior());

        // El investigador consulta sus alertas; ninguna es de otro investigador.
        assertEquals(2, servicioAlertas.alertasDe(ana, true).size());
        assertEquals(0, servicioAlertas.alertasDe(beto, true).size());
        assertTrue(servicioAlertas.marcarEntregada(a.id()));
        assertEquals(1, servicioAlertas.alertasDe(ana, true).size());
        assertEquals(2, servicioAlertas.alertasDe(ana, false).size());
    }

    @Test
    void consultasSinAlertasNoGeneranAlertasPeroSePuedenSuscribirDespues() throws Exception {
        Consulta c = servicio.consultar(ana, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);
        VersionEvidencia v2 = publicar(2);
        assertEquals(0, servicioAlertas.reevaluar(v2).get(ESPERA, TimeUnit.SECONDS).size());

        assertTrue(servicio.activarAlertas(c.id()));          // el investigador se suscribe después
        VersionEvidencia v4 = publicar(4);
        assertEquals(1, servicioAlertas.reevaluar(v4).get(ESPERA, TimeUnit.SECONDS).size());
    }

    @Test
    void alPublicarEvidenciaLasAlertasSeGeneranSolas() throws Exception {
        servicio.consultar(ana, PREGUNTA, true).get(ESPERA, TimeUnit.SECONDS);
        servicioAlertas.escuchar(gestor);

        publicar(2); // el gestor avisa y ServicioAlertas reevalúa en segundo plano

        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(ESPERA);
        List<Alerta> lista = List.of();
        while (lista.isEmpty() && System.nanoTime() < limite) {
            lista = servicioAlertas.alertasDe(ana, true);
            if (lista.isEmpty()) Thread.onSpinWait();
        }
        assertEquals(1, lista.size());
    }

    @Test
    void reevaluarAlertasNoBloqueaLasConsultasNormales() throws Exception {
        servicio.consultar(ana, PREGUNTA, true).get(ESPERA, TimeUnit.SECONDS);
        VersionEvidencia v2 = publicar(2);

        // La reevaluación (versión 2) se queda detenida dentro del motor...
        motor.debeEsperar = llamada -> llamada.version() == 2 && llamada.pregunta().equals(PREGUNTA);
        motor.entradas = new CountDownLatch(1);
        CompletableFuture<List<Alerta>> reevaluacion = servicioAlertas.reevaluar(v2);
        assertTrue(motor.entradas.await(ESPERA, TimeUnit.SECONDS));

        // ...y una consulta normal con otra pregunta se completa sin esperar.
        Consulta otra = servicio.consultar(beto, "{\"tipo\":\"energia\"}", false).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(Consulta.Estado.COMPLETADA, otra.estado());
        assertFalse(reevaluacion.isDone());

        motor.liberar.countDown();
        assertEquals(1, reevaluacion.get(ESPERA, TimeUnit.SECONDS).size());
    }

    @Test
    void unaReevaluacionFallidaNoImpideLasOtras() throws Exception {
        Consulta mala = servicio.consultar(ana, "{\"tipo\":\"x\"}", true).get(ESPERA, TimeUnit.SECONDS);
        Consulta buena = servicio.consultar(beto, PREGUNTA, true).get(ESPERA, TimeUnit.SECONDS);
        assertEquals(Consulta.Estado.COMPLETADA, mala.estado());
        // Se fuerza que la reevaluación de la primera falle al preguntarle de nuevo.
        MotorConsultas motorQueFallaConLaPrimera = (version, pregunta) -> {
            if (pregunta.contains("\"x\"")) throw new ConsultaException("falla al reevaluar");
            return motor.consultar(version, pregunta);
        };
        try (ServicioAlertas conFallo = new ServicioAlertas(motorQueFallaConLaPrimera, consultas, alertas, 2)) {
            List<Alerta> nuevas = conFallo.reevaluar(publicar(2)).get(ESPERA, TimeUnit.SECONDS);
            assertEquals(1, nuevas.size());
            assertEquals(buena.id(), nuevas.get(0).idConsulta());
        }
    }

    // ---- reinicio ------------------------------------------------------------------

    @Test
    void trasReiniciarSeConservanVersionesYConsultas() throws Exception {
        servicio.consultar(ana, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);
        publicar(2);

        GestorEvidencia reabierto = new GestorEvidencia(temp.resolve("versiones"));
        assertEquals(2, reabierto.actual().numero());
        try (ServicioConsultas nuevo = new ServicioConsultas(reabierto, motor, new ConsultaRepository(BDPrueba.conexiones()), 2)) {
            Consulta c = nuevo.consultar(ana, PREGUNTA, false).get(ESPERA, TimeUnit.SECONDS);
            assertEquals(2, c.numeroVersion());
            assertEquals(2, nuevo.historial(ana).size());
        }
    }

    @Test
    void elCodigoNoCompartaConexionesEntreHilos() throws Exception {
        // Muchas consultas a la vez: si se compartiera una conexión JDBC habría errores o datos mezclados.
        List<CompletableFuture<Consulta>> futuros = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            futuros.add(servicio.consultar(i % 2 == 0 ? ana : beto, "{\"tipo\":\"energia\",\"i\":" + i + "}", false));
        }
        for (CompletableFuture<Consulta> f : futuros) {
            assertEquals(Consulta.Estado.COMPLETADA, f.get(ESPERA, TimeUnit.SECONDS).estado());
        }
        assertEquals(20, servicio.historial(ana).size());
        assertEquals(20, servicio.historial(beto).size());
        for (Consulta c : servicio.historial(ana)) {
            Map<?, ?> p = (Map<?, ?>) Json.leer(c.pregunta());
            assertEquals(0L, ((Long) p.get("i")) % 2); // cada consulta quedó con SU pregunta
        }
    }
}
