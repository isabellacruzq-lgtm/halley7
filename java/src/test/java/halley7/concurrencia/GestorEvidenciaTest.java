package halley7.concurrencia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GestorEvidenciaTest {

    @TempDir
    Path temp;

    private Path evidencia(String nombre, String contenido) throws IOException {
        Path p = temp.resolve(nombre);
        Files.writeString(p, contenido, StandardCharsets.UTF_8);
        return p;
    }

    @Test
    void publicaVersionesNumeradasYLaActualEsLaUltima() throws IOException {
        GestorEvidencia g = new GestorEvidencia(temp.resolve("versiones"));
        assertThrows(IllegalStateException.class, g::actual); // todavía no hay nada

        VersionEvidencia v1 = g.publicar(evidencia("a.json", "{\"ok\":true,\"n\":1}"));
        VersionEvidencia v2 = g.publicar(evidencia("b.json", "{\"ok\":true,\"n\":2}"));

        assertEquals(1, v1.numero());
        assertEquals(2, v2.numero());
        assertSame(v2, g.actual());
        assertEquals(2, g.todas().size());
        assertTrue(g.buscar(1).isPresent());
    }

    @Test
    void laVersionAntiguaNoCambiaCuandoLlegaUnaNueva() throws IOException {
        GestorEvidencia g = new GestorEvidencia(temp.resolve("versiones"));
        VersionEvidencia v1 = g.publicar(evidencia("a.json", "{\"ok\":true,\"n\":1}"));
        String antes = Files.readString(v1.archivo());

        g.publicar(evidencia("b.json", "{\"ok\":true,\"n\":2}"));

        assertEquals(antes, Files.readString(v1.archivo()));
        assertTrue(g.esIntegra(v1));
    }

    @Test
    void contenidoIdenticoNoCreaVersionNueva() throws IOException {
        GestorEvidencia g = new GestorEvidencia(temp.resolve("versiones"));
        VersionEvidencia v1 = g.publicar(evidencia("a.json", "{\"ok\":true,\"n\":1}"));
        assertSame(v1, g.publicar(evidencia("copia.json", "{\"ok\":true,\"n\":1}")));
        assertEquals(1, g.todas().size());
    }

    @Test
    void rechazaEvidenciaInvalida() throws IOException {
        GestorEvidencia g = new GestorEvidencia(temp.resolve("versiones"));
        assertThrows(IllegalArgumentException.class, () -> g.publicar(evidencia("x.json", "esto no es json")));
        assertThrows(IllegalArgumentException.class, () -> g.publicar(evidencia("y.json", "{\"ok\":false}")));
        assertEquals(0, g.todas().size());
    }

    @Test
    void detectaSiUnaVersionFueModificada() throws IOException {
        GestorEvidencia g = new GestorEvidencia(temp.resolve("versiones"));
        VersionEvidencia v1 = g.publicar(evidencia("a.json", "{\"ok\":true,\"n\":1}"));
        v1.archivo().toFile().setWritable(true);
        Files.writeString(v1.archivo(), "{\"ok\":true,\"n\":99}");
        assertFalse(g.esIntegra(v1));
    }

    @Test
    void recuperaLasVersionesExistentesAlReabrir() throws IOException {
        Path carpeta = temp.resolve("versiones");
        GestorEvidencia g = new GestorEvidencia(carpeta);
        g.publicar(evidencia("a.json", "{\"ok\":true,\"n\":1}"));
        g.publicar(evidencia("b.json", "{\"ok\":true,\"n\":2}"));

        GestorEvidencia reabierto = new GestorEvidencia(carpeta);
        assertEquals(2, reabierto.actual().numero());
        assertEquals(3, reabierto.publicar(evidencia("c.json", "{\"ok\":true,\"n\":3}")).numero());
    }

    @Test
    void avisaALosOyentesAlPublicar() throws IOException {
        GestorEvidencia g = new GestorEvidencia(temp.resolve("versiones"));
        AtomicInteger ultima = new AtomicInteger();
        g.alPublicar(v -> ultima.set(v.numero()));
        g.publicar(evidencia("a.json", "{\"ok\":true}"));
        assertEquals(1, ultima.get());
    }
}
