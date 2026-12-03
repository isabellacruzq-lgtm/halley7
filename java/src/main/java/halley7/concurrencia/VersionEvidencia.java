package halley7.concurrencia;

import java.nio.file.Path;
import java.time.Instant;

/**
 * Una "foto" inmutable de la evidencia integrada por Haskell.
 *
 * @param numero      1, 2, 3... sube cada vez que llega evidencia nueva
 * @param archivo     copia de solo lectura del salida.json de esa versión
 * @param hashSha256  huella del contenido; sirve para comprobar que nadie lo tocó
 * @param creada      momento en que se publicó la versión
 */
public record VersionEvidencia(int numero, Path archivo, String hashSha256, Instant creada) { }
