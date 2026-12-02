package halley7.concurrencia;

import java.nio.file.Files;
import java.nio.file.Path;

/** Encuentra las carpetas del proyecto, ejecutes las pruebas desde la raíz o desde java/. */
final class Rutas {

    private Rutas() { }

    private static Path buscar(String relativa) {
        for (String base : new String[] {"..", "."}) {
            Path p = Path.of(base, relativa);
            if (Files.exists(p)) return p;
        }
        throw new IllegalStateException("No encontré " + relativa + " (ejecuta las pruebas desde la raíz o desde java/)");
    }

    static Path prolog() { return buscar("prolog"); }

    static Path haskell() { return buscar("haskell"); }

    static Path datos() { return buscar("datos"); }

    /** Evidencia real producida por Haskell (ejemplo guardado en el repositorio). */
    static Path ejemploEvidencia() { return buscar("haskell/ejemplo-salida.json"); }
}
