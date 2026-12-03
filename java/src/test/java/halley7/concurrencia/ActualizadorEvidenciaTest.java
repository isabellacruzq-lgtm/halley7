package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Pruebas con Haskell REAL (necesita runghc en el PATH). No usan MySQL.
 * Se trabaja sobre una COPIA de la carpeta datos/ para no tocar la original.
 */
class ActualizadorEvidenciaTest {

    @TempDir
    Path temp;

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

    private EjecutorHaskell ejecutor(Path datos) {
        return new EjecutorHaskell("runghc", Rutas.haskell(), datos, Duration.ofSeconds(120));
    }

    /** Quita la última tarjeta del archivo: Haskell producirá una evidencia distinta. */
    private static void quitarUltimaLinea(Path archivo) throws IOException {
        List<String> lineas = new ArrayList<>(Files.readAllLines(archivo, StandardCharsets.UTF_8));
        lineas.remove(lineas.size() - 1);
        Files.write(archivo, lineas, StandardCharsets.UTF_8);
    }

    @Test
    void haskellGeneraLaMismaEvidenciaQueElEjemploDelRepositorio() throws Exception {
        Path generado = ejecutor(Rutas.datos()).generar();
        try {
            assertEquals(Files.readString(Rutas.ejemploEvidencia(), StandardCharsets.UTF_8),
                         Files.readString(generado, StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(generado);
        }
    }

    @Test
    void laPrimeraVezCreaLaVersion1YSiNadaCambiaNoCreaOtra() throws Exception {
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        ActualizadorEvidencia act = new ActualizadorEvidencia(ejecutor(Rutas.datos()), gestor);

        ActualizadorEvidencia.Resultado primera = act.actualizar();
        assertTrue(primera.esNueva());
        assertEquals(1, primera.version().numero());

        ActualizadorEvidencia.Resultado segunda = act.actualizar();
        assertFalse(segunda.esNueva());
        assertEquals(1, segunda.version().numero());
        assertEquals(1, gestor.todas().size());
    }

    @Test
    void cuandoCambianLosDatosSeCreaLaVersion2YLaAntiguaQuedaIntacta() throws Exception {
        Path datos = copiaDeDatos();
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        ActualizadorEvidencia act = new ActualizadorEvidencia(ejecutor(datos), gestor);
        VersionEvidencia v1 = act.actualizar().version();
        String contenidoV1 = Files.readString(v1.archivo(), StandardCharsets.UTF_8);

        quitarUltimaLinea(datos.resolve("tarjetas.csv"));
        ActualizadorEvidencia.Resultado r = act.actualizar();

        assertTrue(r.esNueva());
        assertEquals(2, r.version().numero());
        assertEquals(2, gestor.actual().numero());
        assertEquals(contenidoV1, Files.readString(v1.archivo(), StandardCharsets.UTF_8));
        assertTrue(gestor.esIntegra(v1));
    }

    @Test
    void avisaAlosOyentesSoloCuandoHayVersionNueva() throws Exception {
        Path datos = copiaDeDatos();
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        List<Integer> avisos = new CopyOnWriteArrayList<>();
        gestor.alPublicar(v -> avisos.add(v.numero()));
        ActualizadorEvidencia act = new ActualizadorEvidencia(ejecutor(datos), gestor);

        act.actualizar();
        act.actualizar();                       // sin cambios: no avisa
        quitarUltimaLinea(datos.resolve("tarjetas.csv"));
        act.actualizar();

        assertEquals(List.of(1, 2), avisos);
    }

    @Test
    void siHaskellFallaNoSePublicaNadaYLaVersionActualSigueIgual() throws Exception {
        Path datos = copiaDeDatos();
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        ActualizadorEvidencia act = new ActualizadorEvidencia(ejecutor(datos), gestor);
        VersionEvidencia v1 = act.actualizar().version();

        Files.delete(datos.resolve("tarjetas.csv"));   // Haskell no podrá leerlo
        ConsultaException e = assertThrows(ConsultaException.class, act::actualizar);

        assertTrue(e.getMessage().contains("Haskell"), e.getMessage());
        assertEquals(1, gestor.todas().size());
        assertEquals(v1.numero(), gestor.actual().numero());
        assertTrue(gestor.esIntegra(v1));
    }

    @Test
    void siRunghcNoExisteElMensajeLoExplica() throws Exception {
        EjecutorHaskell inexistente = new EjecutorHaskell("runghc-que-no-existe", Rutas.haskell(),
                                                          Rutas.datos(), Duration.ofSeconds(10));
        ConsultaException e = assertThrows(ConsultaException.class, inexistente::generar);
        assertTrue(e.getMessage().contains("PATH"), e.getMessage());
    }

    @Test
    void variasActualizacionesAlMismoTiempoCreanUnaSolaVersion() throws Exception {
        GestorEvidencia gestor = new GestorEvidencia(temp.resolve("versiones"));
        ActualizadorEvidencia act = new ActualizadorEvidencia(ejecutor(Rutas.datos()), gestor);
        int hilos = 4;
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(hilos);
        try {
            List<Future<ActualizadorEvidencia.Resultado>> futuros = new ArrayList<>();
            for (int i = 0; i < hilos; i++) {
                futuros.add(pool.submit(() -> {
                    salida.await();                 // todos arrancan juntos
                    return act.actualizar();
                }));
            }
            salida.countDown();
            long nuevas = 0;
            for (Future<ActualizadorEvidencia.Resultado> f : futuros) {
                if (f.get().esNueva()) nuevas++;
            }
            assertEquals(1, nuevas);                // solo una creó la versión
            assertEquals(1, gestor.todas().size());
        } finally {
            pool.shutdownNow();
        }
    }
}
