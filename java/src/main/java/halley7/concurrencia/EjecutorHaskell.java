package halley7.concurrencia;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Ejecuta el componente Haskell (C1) para generar un salida.json NUEVO.
 *
 * Equivale a escribir en la terminal, desde la carpeta haskell:
 *     runghc -isrc app/Main.hs --datos ../datos --salida <archivo>
 *
 * Este programa solo LANZA a Haskell: la integración de la evidencia sigue
 * estando únicamente en Haskell. El resultado se escribe en un archivo
 * temporal que el llamador debe borrar cuando termine de usarlo.
 */
public final class EjecutorHaskell {

    private final String comando;
    private final Path carpetaHaskell;
    private final Path carpetaDatos;
    private final Duration tiempoMaximo;
    private final Path archivoVivo; // lecturas en vivo (puede ser null o no existir todavía)

    public EjecutorHaskell(String comando, Path carpetaHaskell, Path carpetaDatos, Duration tiempoMaximo) {
        this(comando, carpetaHaskell, carpetaDatos, tiempoMaximo, null);
    }

    /** Igual que el anterior, pero Haskell también lee las lecturas en vivo de "archivoVivo" (si existe). */
    public EjecutorHaskell(String comando, Path carpetaHaskell, Path carpetaDatos, Duration tiempoMaximo, Path archivoVivo) {
        this.archivoVivo = archivoVivo == null ? null : archivoVivo.toAbsolutePath().normalize();
        this.comando = comando;
        this.carpetaHaskell = carpetaHaskell.toAbsolutePath().normalize();
        this.carpetaDatos = carpetaDatos.toAbsolutePath().normalize();
        this.tiempoMaximo = tiempoMaximo;
    }

    /** Corre Haskell y devuelve la ruta de un archivo temporal con el JSON generado. */
    public Path generar() throws ConsultaException {
        Path salida = null;
        Path mensajes = null;
        Process proceso = null;
        boolean bien = false;
        try {
            salida = Files.createTempFile("halley7-haskell-", ".json");
            mensajes = Files.createTempFile("halley7-haskell-", ".txt");
            List<String> orden = new ArrayList<>(List.of(
                comando, "-isrc", "app/Main.hs",
                "--datos", carpetaDatos.toString(),
                "--salida", salida.toString()));
            if (archivoVivo != null) {
                orden.add("--vivo");
                orden.add(archivoVivo.toString());
            }
            ProcessBuilder pb = new ProcessBuilder(orden);
            pb.directory(carpetaHaskell.toFile());
            pb.redirectErrorStream(true);              // lo que Haskell escriba en pantalla va a un archivo
            pb.redirectOutput(mensajes.toFile());      // (no hay riesgo de bloqueo por buffer lleno)
            proceso = pb.start();

            if (!proceso.waitFor(tiempoMaximo.toMillis(), TimeUnit.MILLISECONDS)) {
                proceso.destroyForcibly();
                throw new ConsultaException("Haskell tardó más de " + tiempoMaximo.toSeconds() + " s y se canceló.");
            }
            int codigo = proceso.exitValue();
            if (codigo != 0) {
                throw new ConsultaException("Haskell terminó con error (código " + codigo + "): "
                    + resumir(salida, mensajes));
            }
            bien = true;
            return salida;
        } catch (IOException e) {
            throw new ConsultaException("No pude ejecutar Haskell ('" + comando + "'). ¿Está instalado y en el PATH? "
                + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (proceso != null) proceso.destroyForcibly();
            throw new ConsultaException("Ejecución de Haskell interrumpida.", e);
        } finally {
            borrar(mensajes);
            if (!bien) borrar(salida);   // si falló, nadie va a usar el archivo
        }
    }

    /** Texto útil para el mensaje de error: lo que Haskell escribió en el archivo de salida o en pantalla. */
    private static String resumir(Path salida, Path mensajes) {
        String texto = leer(salida);
        if (texto.isBlank()) texto = leer(mensajes);
        texto = texto.replaceAll("\\s+", " ").trim();
        return texto.length() <= 300 ? texto : texto.substring(0, 300) + "...";
    }

    private static String leer(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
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
