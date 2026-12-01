package halley7.concurrencia;

import halley7.config.Configuracion;
import halley7.db.ConexionBD;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Ejemplo ejecutable de C4 con Prolog REAL y MySQL REAL.
 *
 *   Escena 1: Ana y Beto hacen la misma pregunta al mismo tiempo (versión 1).
 *   Escena 2: llega evidencia nueva (versión 2) mientras una consulta está en curso.
 *   Escena 3: Ana había pedido alertas: se genera UNA alerta y no se repite.
 *
 * La versión 1 es la evidencia de Haskell SIN el pase de tarjeta E008 (todavía
 * no había llegado); la versión 2 es la evidencia completa.
 *
 * Cómo ejecutarlo (desde la carpeta java/, con MySQL encendido y C4 instalado en la base):
 *   mvn -q compile org.codehaus.mojo:exec-maven-plugin:3.1.0:java -Dexec.mainClass=halley7.concurrencia.Demo
 */
public final class Demo {

    private static final String PREGUNTA =
        "{\"tipo\":\"ubicacion\",\"persona\":\"IV-07\",\"modulo\":\"GEN\",\"hora\":\"2041-06-14T01:20:33Z\"}";

    private static final long INICIO = System.nanoTime();

    public static void main(String[] args) throws Exception {
        Path completa = buscar("haskell/ejemplo-salida.json");
        Path prolog = buscar("prolog");
        Path datos = buscar("datos");
        Configuracion config = Configuracion.cargar();

        Path trabajo = Files.createTempDirectory("halley7-demo-");
        GestorEvidencia gestor = new GestorEvidencia(trabajo.resolve("versiones"));
        gestor.publicar(sinEvento(completa, trabajo.resolve("v1.json"), "E008"));

        MotorProlog real = new MotorProlog(config.obtener("prolog.comando", "swipl"), prolog, datos,
                                           Duration.ofSeconds(60), gestor);
        MotorConsultas conPausa = (version, pregunta) -> {   // solo para la demo: alarga la consulta para verla
            escribir("  [" + Thread.currentThread().getName() + "] empieza a consultar con la versión " + version.numero());
            pausa(1500);
            RespuestaConsulta r = real.consultar(version, pregunta);
            escribir("  [" + Thread.currentThread().getName() + "] terminó la versión " + version.numero() + " -> " + r.estado());
            return r;
        };

        Conexiones conexiones = ConexionBD::obtenerConexion;
        ConsultaRepository consultas = new ConsultaRepository(conexiones);
        InvestigadorRepository investigadores = new InvestigadorRepository(conexiones);
        Investigador ana = investigadores.crear("Ana (demo)", "Demo");
        Investigador beto = investigadores.crear("Beto (demo)", "Demo");

        try (ServicioConsultas servicio = new ServicioConsultas(gestor, conPausa, consultas, 4);
             ServicioAlertas alertas = new ServicioAlertas(conPausa, consultas, new AlertaRepository(conexiones), 2)) {

            System.out.println("=== Escena 1: dos investigadores, la misma pregunta, al mismo tiempo (versión 1) ===");
            CompletableFuture<Consulta> deAna = servicio.consultar(ana, PREGUNTA, true);   // Ana pide alertas
            CompletableFuture<Consulta> deBeto = servicio.consultar(beto, PREGUNTA, false);
            mostrar("Ana ", deAna.get(60, TimeUnit.SECONDS));
            mostrar("Beto", deBeto.get(60, TimeUnit.SECONDS));

            System.out.println("\n=== Escena 2: llega evidencia nueva MIENTRAS Beto consulta ===");
            CompletableFuture<Consulta> enCurso = servicio.consultar(beto, PREGUNTA, false);
            VersionEvidencia v2 = gestor.publicar(completa);
            escribir("  llegó la evidencia completa: ahora la versión actual es la " + v2.numero());
            mostrar("Beto (empezó antes de la v2)", enCurso.get(60, TimeUnit.SECONDS));
            mostrar("Beto (pregunta de nuevo)    ", servicio.consultar(beto, PREGUNTA, false).get(60, TimeUnit.SECONDS));

            System.out.println("\n=== Escena 3: alertas ===");
            List<Alerta> nuevas = alertas.reevaluar(v2).get(60, TimeUnit.SECONDS);
            System.out.println("  alertas nuevas al reevaluar la versión 2: " + nuevas.size());
            for (Alerta a : nuevas) {
                System.out.println("  ALERTA para " + ana.nombre() + ": " + a.mensaje());
            }
            System.out.println("  reevaluar la misma versión otra vez: "
                + alertas.reevaluar(v2).get(60, TimeUnit.SECONDS).size() + " alertas nuevas (no se duplica)");

            System.out.println("\n=== Historial de " + ana.nombre() + " (recuperado de MySQL) ===");
            for (Consulta c : servicio.historial(ana)) {
                System.out.println("  #" + c.id() + " " + c.estado() + " versión " + c.numeroVersion()
                    + " -> " + (c.respuesta() == null ? c.error() : c.respuesta().estado()));
            }
            System.out.println("  alertas pendientes de " + ana.nombre() + ": " + alertas.alertasDe(ana, true).size());
        }
    }

    private static void mostrar(String quien, Consulta c) {
        System.out.println("  " + quien + ": consulta #" + c.id() + " " + c.estado() + ", versión de evidencia "
            + c.numeroVersion() + ", respuesta: " + (c.respuesta() == null ? c.error() : c.respuesta().estado()));
    }

    private static void escribir(String texto) {
        System.out.printf("%6.2fs %s%n", (System.nanoTime() - INICIO) / 1e9, texto);
    }

    private static void pausa(long milisegundos) {
        try {
            Thread.sleep(milisegundos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Copia de la evidencia sin el evento indicado (simula evidencia que todavía no llegó). */
    @SuppressWarnings("unchecked")
    private static Path sinEvento(Path completa, Path destino, String idEvento) throws IOException {
        Map<String, Object> raiz = (Map<String, Object>) Json.leer(Files.readString(completa, StandardCharsets.UTF_8));
        List<Object> linea = new ArrayList<>((List<Object>) raiz.get("linea_tiempo"));
        linea.removeIf(e -> idEvento.equals(((Map<?, ?>) e).get("id")));
        raiz.put("linea_tiempo", linea);
        Files.writeString(destino, Json.escribir(raiz), StandardCharsets.UTF_8);
        return destino;
    }

    private static Path buscar(String relativa) {
        for (String base : new String[] {"..", "."}) {
            Path p = Path.of(base, relativa);
            if (Files.exists(p)) return p;
        }
        throw new IllegalStateException("No encontré " + relativa + ". Ejecuta la demo desde la carpeta java/.");
    }
}
