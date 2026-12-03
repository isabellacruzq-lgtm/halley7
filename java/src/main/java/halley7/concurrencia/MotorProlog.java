package halley7.concurrencia;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Ejecuta el motor Prolog (carpeta prolog/) para responder UNA pregunta.
 *
 * Equivale a escribir en la terminal, desde la carpeta prolog:
 *     swipl -q -s main.pl -- <salida.json de la versión> <carpeta datos>
 * La pregunta (JSON) se envía por la entrada estándar y la respuesta (JSON)
 * se lee de la salida estándar.
 *
 * Cada consulta lanza su PROPIO proceso, así que varias consultas pueden
 * ejecutarse al mismo tiempo sin compartir nada. Las reglas de deducción
 * están solo en Prolog; este programa únicamente lo ejecuta.
 */
public final class MotorProlog implements MotorConsultas {

    private final String comando;
    private final Path carpetaProlog;
    private final Path carpetaDatos;
    private final Duration tiempoMaximo;
    private final GestorEvidencia gestor; // opcional: para comprobar la integridad antes de consultar

    public MotorProlog(String comando, Path carpetaProlog, Path carpetaDatos, Duration tiempoMaximo,
                       GestorEvidencia gestor) {
        this.comando = comando;
        this.carpetaProlog = carpetaProlog.toAbsolutePath().normalize();
        this.carpetaDatos = carpetaDatos.toAbsolutePath().normalize();
        this.tiempoMaximo = tiempoMaximo;
        this.gestor = gestor;
    }

    @Override
    public RespuestaConsulta consultar(VersionEvidencia version, String pregunta) throws ConsultaException {
        if (gestor != null && !gestor.esIntegra(version)) {
            throw new ConsultaException("La versión " + version.numero()
                + " de la evidencia fue modificada: no se usa para responder.");
        }
        Path salida = null;
        Path errores = null;
        Process proceso = null;
        try {
            salida = Files.createTempFile("halley7-prolog-", ".out");
            errores = Files.createTempFile("halley7-prolog-", ".err");
            ProcessBuilder pb = new ProcessBuilder(List.of(
                comando, "-q", "-s", "main.pl", "--",
                version.archivo().toAbsolutePath().toString(), carpetaDatos.toString()));
            pb.directory(carpetaProlog.toFile());
            pb.redirectOutput(salida.toFile());   // se lee al terminar: no hay riesgo de bloqueo por buffer lleno
            pb.redirectError(errores.toFile());
            proceso = pb.start();

            try (OutputStream entrada = proceso.getOutputStream()) {
                entrada.write(pregunta.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // Si Prolog ya terminó, esto falla; el resultado real se revisa abajo.
            }

            if (!proceso.waitFor(tiempoMaximo.toMillis(), TimeUnit.MILLISECONDS)) {
                proceso.destroyForcibly();
                throw new ConsultaException("Prolog superó el tiempo máximo de " + tiempoMaximo.toSeconds() + " s.");
            }
            String texto = Files.readString(salida, StandardCharsets.UTF_8).trim();
            int inicio = texto.indexOf('{');
            if (proceso.exitValue() != 0 || inicio < 0) {
                String detalle = Files.readString(errores, StandardCharsets.UTF_8).trim();
                throw new ConsultaException("Prolog terminó con código " + proceso.exitValue()
                    + (detalle.isEmpty() ? "" : ": " + resumir(detalle)));
            }
            return RespuestaConsulta.desdeJson(texto.substring(inicio));
        } catch (IOException e) {
            throw new ConsultaException("No pude ejecutar '" + comando + "' (¿está SWI-Prolog instalado y en el PATH?): "
                + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (proceso != null) proceso.destroyForcibly();
            throw new ConsultaException("Consulta interrumpida.", e);
        } finally {
            borrar(salida);
            borrar(errores);
        }
    }

    private static String resumir(String texto) {
        return texto.length() <= 300 ? texto : texto.substring(0, 300) + "...";
    }

    private static void borrar(Path p) {
        if (p != null) {
            try {
                Files.deleteIfExists(p);
            } catch (IOException ignorado) {
                // un archivo temporal que no se borra no afecta al resultado
            }
        }
    }
}
