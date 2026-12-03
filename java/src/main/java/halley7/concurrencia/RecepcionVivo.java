package halley7.concurrencia;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Recibe las lecturas en vivo del simulador (Julia, C3) por HTTP.
 *
 *   POST http://127.0.0.1:8080/api/evidencia      (cuerpo: una lectura en JSON)
 *
 * Por cada lectura:
 *   1. Se valida (JSON válido, con "origen" SIMULADA_EN_VIVO, "id", "tipo" y "fecha_hora"). Si no, responde 400.
 *   2. Si el "id" ya se recibió, responde igual que si fuera nueva ("duplicado": true)
 *      y NO la guarda otra vez: así Julia puede reintentar sin duplicar evidencia.
 *   3. Si es nueva, se escribe en el archivo en-vivo.jsonl y se fuerza al disco.
 *      Solo DESPUÉS de eso se responde {"aceptado":true,"id":"..."} (201).
 *   4. Se pide actualizar la evidencia: Haskell vuelve a integrar todo y, si hay
 *      cambios, nace una versión nueva (las anteriores no se tocan) y salta
 *      ServicioAlertas. Esto ocurre en segundo plano para no hacer esperar a Julia.
 *
 * Los archivos originales de datos/ nunca se modifican: las lecturas viven aparte.
 */
public final class RecepcionVivo implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(RecepcionVivo.class.getName());
    private static final int MAXIMO_BYTES = 64 * 1024;
    private static final Set<String> TIPOS = Set.of("tarjeta", "presencia", "temperatura");

    private final Path archivo;
    private final ActualizadorEvidencia actualizador;
    private final HttpServer servidor;
    private final ExecutorService fondo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "recepcion-actualiza");
        t.setDaemon(true);
        return t;
    });

    private final Set<String> idsVistos = new HashSet<>(); // se toca solo dentro de synchronized
    private final AtomicBoolean actualizacionPendiente = new AtomicBoolean(false);
    private int nuevas = 0;
    private int duplicadas = 0;
    private int rechazadas = 0;

    /** puerto 0 = que el sistema elija uno libre (útil en las pruebas). */
    public RecepcionVivo(Path archivo, ActualizadorEvidencia actualizador, int puerto) throws IOException {
        this.archivo = archivo.toAbsolutePath().normalize();
        this.actualizador = actualizador;
        Files.createDirectories(this.archivo.getParent());
        cargarIdsYaGuardados();
        // Solo escucha en 127.0.0.1: nadie de fuera de este computador puede enviar lecturas.
        this.servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), puerto), 0);
        servidor.createContext("/api/evidencia", this::atender);
        servidor.setExecutor(Executors.newFixedThreadPool(4, r -> {
            Thread t = new Thread(r, "recepcion-http");
            t.setDaemon(true);
            return t;
        }));
    }

    public void iniciar() {
        servidor.start();
    }

    public int puerto() {
        return servidor.getAddress().getPort();
    }

    public Path archivo() {
        return archivo;
    }

    public synchronized String resumen() {
        return nuevas + " nuevas, " + duplicadas + " repetidas, " + rechazadas + " rechazadas";
    }

    /** Si el programa se reinicia, las lecturas ya guardadas se siguen reconociendo como repetidas. */
    private void cargarIdsYaGuardados() throws IOException {
        if (!Files.exists(archivo)) {
            return;
        }
        for (String linea : Files.readAllLines(archivo, StandardCharsets.UTF_8)) {
            if (linea.isBlank()) continue;
            try {
                Object o = Json.leer(linea);
                if (o instanceof Map<?, ?> m && m.get("id") instanceof String id) {
                    idsVistos.add(id);
                }
            } catch (IllegalArgumentException ignorada) {
                // una línea dañada no impide arrancar; Haskell la reportará como problema
            }
        }
    }

    // ------------------------------------------------------------ HTTP

    private void atender(HttpExchange ex) throws IOException {
        try {
            if (!"POST".equals(ex.getRequestMethod())) {
                ex.getResponseHeaders().set("Allow", "POST");
                responder(ex, 405, error("Solo se acepta POST"));
                return;
            }
            byte[] cuerpo = leerCuerpo(ex.getRequestBody());
            if (cuerpo == null) {
                contarRechazada();
                responder(ex, 413, error("La lectura es demasiado grande"));
                return;
            }
            Resultado r = recibir(new String(cuerpo, StandardCharsets.UTF_8));
            responder(ex, r.codigo(), r.json());
        } catch (IOException | RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Error atendiendo una lectura: " + e);
            responder(ex, 500, error("No se pudo guardar la lectura"));
        } finally {
            ex.close();
        }
    }

    private record Resultado(int codigo, String json) { }

    /** Lógica completa de una lectura (separada de HTTP para poder probarla). */
    synchronized Resultado recibir(String texto) throws IOException {
        Map<String, Object> lectura;
        try {
            Object o = Json.leer(texto);
            if (!(o instanceof Map<?, ?>)) {
                throw new IllegalArgumentException("se esperaba un objeto JSON");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) o;
            lectura = m;
        } catch (IllegalArgumentException e) {
            rechazadas++;
            return new Resultado(400, error("JSON inválido: " + e.getMessage()));
        }
        Object id = lectura.get("id");
        Object tipo = lectura.get("tipo");
        Object fecha = lectura.get("fecha_hora");
        if (!(id instanceof String ids) || ids.isBlank() || ids.length() > 100) {
            rechazadas++;
            return new Resultado(400, error("Falta 'id' (texto)"));
        }
        if (!"SIMULADA_EN_VIVO".equals(lectura.get("origen"))) {
            rechazadas++;
            return new Resultado(400, error("'origen' debe ser SIMULADA_EN_VIVO"));
        }
        if (!(tipo instanceof String t) || !TIPOS.contains(t)) {
            rechazadas++;
            return new Resultado(400, error("'tipo' debe ser tarjeta, presencia o temperatura"));
        }
        if (!(fecha instanceof String f) || f.isBlank()) {
            rechazadas++;
            return new Resultado(400, error("Falta 'fecha_hora'"));
        }
        if (idsVistos.contains(ids)) {
            duplicadas++;
            return new Resultado(200, aceptada(ids, true));
        }
        // Una lectura = una línea. Json.escribir la deja compacta y sin saltos de línea.
        String linea = Json.escribir(lectura) + "\n";
        // SYNC: la escritura llega al disco antes de que el método termine.
        Files.write(archivo, linea.getBytes(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.SYNC);
        idsVistos.add(ids);
        nuevas++;
        pedirActualizacion();
        return new Resultado(201, aceptada(ids, false));
    }

    /**
     * Pide a Haskell que integre de nuevo. Si llegan muchas lecturas seguidas, no se lanza una
     * ejecución por lectura: la que está corriendo repite una vez más al terminar y ya las incluye todas.
     */
    private void pedirActualizacion() {
        actualizacionPendiente.set(true);
        fondo.execute(() -> {
            while (actualizacionPendiente.getAndSet(false)) {
                try {
                    ActualizadorEvidencia.Resultado r = actualizador.actualizar();
                    if (r.esNueva()) {
                        LOG.log(System.Logger.Level.INFO, "Lecturas en vivo -> evidencia versión " + r.version().numero());
                    }
                } catch (ConsultaException | RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "No se pudo integrar las lecturas en vivo: " + e.getMessage());
                }
            }
        });
    }

    /** Espera a que termine la integración pendiente (para las pruebas y para cerrar con orden). */
    boolean esperarActualizaciones(long milisegundos) throws InterruptedException {
        long limite = System.currentTimeMillis() + milisegundos;
        while (System.currentTimeMillis() < limite) {
            if (!actualizacionPendiente.get() && vacioElHilo()) return true;
            Thread.sleep(50);
        }
        return false;
    }

    private boolean vacioElHilo() {
        // Una tarea vacía que termina => lo anterior ya terminó (el hilo es único).
        try {
            fondo.submit(() -> { }).get();
            return !actualizacionPendiente.get();
        } catch (Exception e) {
            return true;
        }
    }

    private synchronized void contarRechazada() {
        rechazadas++;
    }

    // ------------------------------------------------------------ utilidades

    private static byte[] leerCuerpo(InputStream in) throws IOException {
        byte[] datos = in.readNBytes(MAXIMO_BYTES + 1);
        return datos.length > MAXIMO_BYTES ? null : datos;
    }

    private static void responder(HttpExchange ex, int codigo, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(codigo, bytes.length);
        ex.getResponseBody().write(bytes);
    }

    private static String aceptada(String id, boolean duplicado) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("aceptado", true);
        m.put("id", id);
        if (duplicado) m.put("duplicado", true);
        return Json.escribir(m);
    }

    private static String error(String mensaje) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("aceptado", false);
        m.put("error", mensaje);
        return Json.escribir(m);
    }

    @Override
    public void close() {
        servidor.stop(0);
        fondo.shutdownNow();
    }
}
