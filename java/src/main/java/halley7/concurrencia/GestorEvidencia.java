package halley7.concurrencia;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Administra las VERSIONES de la evidencia.
 *
 * Cada vez que llega evidencia nueva (un salida.json nuevo de Haskell) se guarda
 * una copia en  <carpeta>/v<N>/salida.json  y se marca como solo lectura.
 * Esa copia NUNCA se vuelve a escribir: así una consulta que ya empezó con la
 * versión 1 sigue leyendo exactamente los mismos bytes aunque ya exista la 2.
 *
 * Seguridad entre hilos:
 *  - publicar() es synchronized: dos publicaciones a la vez se ponen en fila.
 *  - actual() solo lee un valor "volatile": nunca bloquea a las consultas.
 *  - el archivo se escribe completo ANTES de que la versión sea visible.
 */
public final class GestorEvidencia {

    static final String NOMBRE_ARCHIVO = "salida.json";

    private final Path carpeta;
    private final int numeroInicial; // número de la primera versión cuando la carpeta está vacía
    private final ConcurrentSkipListMap<Integer, VersionEvidencia> versiones = new ConcurrentSkipListMap<>();
    private final List<Consumer<VersionEvidencia>> oyentes = new CopyOnWriteArrayList<>();
    private volatile VersionEvidencia actual;

    /** Abre la carpeta de versiones y recupera las que ya existían en disco. La primera versión será la 1. */
    public GestorEvidencia(Path carpeta) throws IOException {
        this(carpeta, 1);
    }

    /**
     * Igual que el anterior, pero si la carpeta está vacía la primera versión será "numeroInicial".
     * Sirve cuando la base de datos ya tiene versiones anteriores y no se quiere repetir sus números.
     */
    public GestorEvidencia(Path carpeta, int numeroInicial) throws IOException {
        this.carpeta = carpeta;
        this.numeroInicial = numeroInicial;
        Files.createDirectories(carpeta);
        List<Path> carpetas;
        try (Stream<Path> s = Files.list(carpeta)) {
            carpetas = s.filter(Files::isDirectory).toList();
        }
        for (Path c : carpetas) {
            String nombre = c.getFileName().toString();
            Path archivo = c.resolve(NOMBRE_ARCHIVO);
            if (nombre.matches("v[0-9]+") && Files.isRegularFile(archivo)) {
                int numero = Integer.parseInt(nombre.substring(1));
                byte[] bytes = Files.readAllBytes(archivo);
                Instant creada = Files.getLastModifiedTime(archivo).toInstant();
                versiones.put(numero, new VersionEvidencia(numero, archivo, sha256(bytes), creada));
            }
        }
        if (!versiones.isEmpty()) {
            actual = versiones.lastEntry().getValue();
        }
    }

    /**
     * Crea una versión nueva a partir de un salida.json.
     * Si el contenido es idéntico a la versión actual no se crea nada (devuelve la actual).
     */
    public VersionEvidencia publicar(Path origen) throws IOException {
        byte[] bytes = Files.readAllBytes(origen);
        validar(bytes);
        VersionEvidencia nueva;
        synchronized (this) {
            VersionEvidencia ultima = actual;
            String hash = sha256(bytes);
            if (ultima != null && ultima.hashSha256().equals(hash)) {
                return ultima;
            }
            int numero = (ultima == null) ? numeroInicial : ultima.numero() + 1;
            Path destinoCarpeta = carpeta.resolve("v" + numero);
            Files.createDirectories(destinoCarpeta);
            Path destino = destinoCarpeta.resolve(NOMBRE_ARCHIVO);
            // Se escribe a un archivo temporal y luego se mueve: nadie ve un archivo a medias.
            Path temporal = Files.createTempFile(destinoCarpeta, "tmp", ".json");
            Files.write(temporal, bytes);
            Files.move(temporal, destino, StandardCopyOption.ATOMIC_MOVE);
            File f = destino.toFile();
            if (!f.setWritable(false)) {
                // En algunos sistemas no se puede; la huella SHA-256 detecta cualquier cambio igualmente.
                System.getLogger(GestorEvidencia.class.getName())
                      .log(System.Logger.Level.WARNING, "No pude marcar como solo lectura " + destino);
            }
            nueva = new VersionEvidencia(numero, destino, hash, Instant.now());
            versiones.put(numero, nueva);
            actual = nueva; // desde aquí las consultas NUEVAS ya usan la versión nueva
        }
        for (Consumer<VersionEvidencia> oyente : oyentes) {
            oyente.accept(nueva);
        }
        return nueva;
    }

    /** Versión que usarán las consultas nuevas. */
    public VersionEvidencia actual() {
        VersionEvidencia v = actual;
        if (v == null) {
            throw new IllegalStateException("Todavía no hay ninguna versión de evidencia publicada.");
        }
        return v;
    }

    public Optional<VersionEvidencia> buscar(int numero) {
        return Optional.ofNullable(versiones.get(numero));
    }

    public List<VersionEvidencia> todas() {
        return new ArrayList<>(versiones.values());
    }

    /** Registra una acción que se ejecuta cada vez que se publica una versión nueva. */
    public void alPublicar(Consumer<VersionEvidencia> oyente) {
        oyentes.add(oyente);
    }

    /** Comprueba que el archivo sigue idéntico a cuando se publicó. */
    public boolean esIntegra(VersionEvidencia v) {
        try {
            return sha256(Files.readAllBytes(v.archivo())).equals(v.hashSha256());
        } catch (IOException e) {
            return false;
        }
    }

    private static void validar(byte[] bytes) {
        Object json;
        try {
            json = Json.leer(new String(bytes, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("El archivo de evidencia no es JSON válido: " + e.getMessage(), e);
        }
        if (!(json instanceof Map<?, ?> mapa) || !Boolean.TRUE.equals(mapa.get("ok"))) {
            throw new IllegalArgumentException("El archivo de evidencia no tiene \"ok\": true (¿falló Haskell?).");
        }
    }

    public static String sha256(byte[] bytes) {
        try {
            byte[] resumen = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(64);
            for (byte b : resumen) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
