package halley7;

import halley7.concurrencia.ActualizadorEvidencia;
import halley7.concurrencia.Alerta;
import halley7.concurrencia.AlertaRepository;
import halley7.concurrencia.Conexiones;
import halley7.concurrencia.Consulta;
import halley7.concurrencia.CustodiaIntegrada;
import halley7.informes.Informe;
import halley7.concurrencia.ConsultaException;
import halley7.concurrencia.ConsultaRepository;
import halley7.concurrencia.EjecutorHaskell;
import halley7.concurrencia.GestorEvidencia;
import halley7.concurrencia.Investigador;
import halley7.concurrencia.InvestigadorRepository;
import halley7.concurrencia.Json;
import halley7.concurrencia.MotorProlog;
import halley7.concurrencia.RecepcionVivo;
import halley7.concurrencia.ServicioAlertas;
import halley7.concurrencia.ServicioConsultas;
import halley7.concurrencia.SimuladorJulia;
import halley7.concurrencia.VersionEvidencia;
import halley7.config.Configuracion;
import halley7.db.ConexionBD;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.concurrent.TimeUnit;

/**
 * Programa principal de Halley-7: menú de consola que arranca iniciar.bat.
 *
 * Java es el coordinador: al arrancar prepara todo y después, cuando se necesita,
 * ejecuta Haskell (integra la evidencia) y Prolog (responde las preguntas).
 *
 *   1) comprueba config.properties y la conexión con MySQL
 *   2) ejecuta Haskell para tener la evidencia (versión 1, 2, ...)
 *   3) muestra el menú
 *
 * También recibe por HTTP (127.0.0.1:8080) las lecturas en vivo del simulador de Julia (C3):
 * se guardan aparte, Haskell las integra y se publica una versión nueva de la evidencia.
 *
 * Incluye custodia (C5) e informes (C6) para consultas nuevas.
 */
public final class Principal {

    private static final String AGENCIA_POR_DEFECTO = "Consola Halley-7";
    private static final String DIA_DEL_CASO = "2041-06-14";
    // [fecha opcional] HH:MM[:SS] [Z opcional]; la fecha se separa de la hora con espacio o con T
    private static final java.util.regex.Pattern FORMATO_HORA = java.util.regex.Pattern.compile(
        "(?:(\\d{4}-\\d{2}-\\d{2})[ T])?(\\d{2}):(\\d{2})(?::(\\d{2}))?Z?");

    private final Scanner teclado; // un solo lector del teclado para todo el programa
    private final ServicioConsultas consultas;
    private final ServicioAlertas alertas;
    private final ActualizadorEvidencia actualizador;
    private final GestorEvidencia gestor;
    private final Investigador investigador;
    private final RecepcionVivo recepcion;
    private final SimuladorJulia simulador;
    private final CustodiaIntegrada custodia;

    private Principal(Scanner teclado, ServicioConsultas consultas, ServicioAlertas alertas,
                      ActualizadorEvidencia actualizador, GestorEvidencia gestor, Investigador investigador,
                      RecepcionVivo recepcion, SimuladorJulia simulador, CustodiaIntegrada custodia) {
        this.custodia = custodia;
        this.teclado = teclado;
        this.consultas = consultas;
        this.alertas = alertas;
        this.actualizador = actualizador;
        this.gestor = gestor;
        this.investigador = investigador;
        this.recepcion = recepcion;
        this.simulador = simulador;
    }

    public static void main(String[] args) {
        System.out.println("=== HALLEY-7 · Sistema forense de la estación ===");
        try {
            arrancar();
        } catch (IllegalStateException | ConsultaException | SQLException | IOException e) {
            System.err.println();
            System.err.println("No se pudo iniciar: " + e.getMessage());
            System.exit(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Prepara todo y entra al menú. Cualquier problema se explica con un mensaje claro. */
    private static void arrancar() throws ConsultaException, SQLException, IOException, InterruptedException {
        Configuracion config = Configuracion.cargar();

        System.out.print("Comprobando MySQL... ");
        Conexiones conexiones = ConexionBD::obtenerConexion;
        comprobarBaseDeDatos();
        System.out.println("bien.");

        Path raiz = buscarRaiz();
        Path datos = raiz.resolve("datos");
        ConsultaRepository repoConsultas = new ConsultaRepository(conexiones);
        // Si la carpeta de versiones está vacía pero la base ya tiene versiones, se sigue la numeración de la base.
        GestorEvidencia gestor = new GestorEvidencia(raiz.resolve("evidencia-versiones"),
            repoConsultas.ultimaVersionRegistrada() + 1);
        Path carpetaVivo = raiz.resolve("evidencia-vivo");
        EjecutorHaskell haskell = new EjecutorHaskell(config.obtener("haskell.comando", "runghc"),
            raiz.resolve("haskell"), datos, Duration.ofSeconds(120), carpetaVivo.resolve("en-vivo.jsonl"));
        ActualizadorEvidencia actualizador = new ActualizadorEvidencia(haskell, gestor);

        System.out.print("Integrando la evidencia con Haskell... ");
        ActualizadorEvidencia.Resultado inicial = actualizador.actualizar();
        System.out.println("versión " + inicial.version().numero() + (inicial.esNueva() ? " (nueva)." : " (sin cambios)."));

        MotorProlog prolog = new MotorProlog(config.obtener("prolog.comando", "swipl"),
            raiz.resolve("prolog"), datos, Duration.ofSeconds(60), gestor);

        CustodiaIntegrada custodia = new CustodiaIntegrada(conexiones, raiz, config.obtener("prolog.comando", "swipl"));
        try (ServicioConsultas consultas = new ServicioConsultas(gestor, prolog, repoConsultas, 4, custodia);
             ServicioAlertas alertas = new ServicioAlertas(prolog, repoConsultas, new AlertaRepository(conexiones), 2)) {
            alertas.escuchar(gestor); // evidencia nueva -> se reevalúan las consultas con alertas

            int puerto = Integer.parseInt(config.obtener("recepcion.puerto", "8080"));
            RecepcionVivo recepcion = new RecepcionVivo(carpetaVivo.resolve("en-vivo.jsonl"), actualizador, puerto);
            SimuladorJulia simulador = new SimuladorJulia(config.obtener("julia.comando", "julia"),
                raiz.resolve("julia"), carpetaVivo.resolve("simulador.log"), puerto);
            recepcion.iniciar();
            System.out.println("Recibiendo lecturas en vivo en http://127.0.0.1:" + recepcion.puerto() + "/api/evidencia");

            Scanner teclado = new Scanner(System.in, StandardCharsets.UTF_8);
            System.out.print("Tu nombre de investigador: ");
            String quien = teclado.hasNextLine() ? teclado.nextLine().trim() : "";
            if (quien.isEmpty()) {
                quien = "Investigador";
            }
            Investigador inv = new InvestigadorRepository(conexiones).buscarOCrear(quien, AGENCIA_POR_DEFECTO);

            try {
                new Principal(teclado, consultas, alertas, actualizador, gestor, inv, recepcion, simulador, custodia).menu();
            } finally {
                simulador.close();
                recepcion.close();
            }
        }
    }

    // ---------------------------------------------------------------- menú

    private void menu() throws InterruptedException {
        System.out.println("\nHola, " + investigador.nombre() + ".");
        while (true) {
            System.out.println("\n--- MENÚ ---");
            System.out.println("1. Hacer una consulta");
            System.out.println("2. Ver mis consultas anteriores");
            System.out.println("3. Ver mis alertas");
            System.out.println("4. Actualizar la evidencia (ejecuta Haskell)");
            System.out.println("5. Ver el estado del sistema");
            System.out.println("6. Simulador de Julia: iniciar / detener");
            System.out.println("7. Consultar cadena de custodia y verificar integridad");
            System.out.println("8. Registrar corrección de evidencia");
            System.out.println("9. Reconstruir consulta histórica");
            System.out.println("10. Generar informe del caso");
            System.out.println("0. Salir");
            String opcion = leer("Elige una opción: ");
            if (opcion == null || opcion.equals("0")) {
                System.out.println("Hasta luego.");
                return;
            }
            try {
                switch (opcion) {
                    case "1" -> hacerConsulta();
                    case "2" -> verConsultas();
                    case "3" -> verAlertas();
                    case "4" -> actualizarEvidencia();
                    case "5" -> verEstado();
                    case "6" -> simuladorJulia();
                    case "7" -> opcionCustodia(7);
                    case "8" -> opcionCustodia(8);
                    case "9" -> opcionCustodia(9);
                    case "10" -> opcionCustodia(10);
                    default -> System.out.println("Opción no válida.");
                }
            } catch (SQLException | IOException | ConsultaException | RuntimeException | java.util.concurrent.ExecutionException
                     | java.util.concurrent.TimeoutException e) {
                // Un error en una opción no cierra el programa: se explica y vuelve al menú.
                System.out.println("Algo salió mal: " + e.getMessage());
            }
        }
    }

    private void hacerConsulta() throws InterruptedException, java.util.concurrent.ExecutionException,
            java.util.concurrent.TimeoutException {
        System.out.println("\nTipos de consulta:");
        System.out.println("  1. ¿Dónde estaba una persona a una hora?      (ubicación)");
        System.out.println("  2. ¿Quién estaba en un módulo en un intervalo? (ocupantes)");
        System.out.println("  3. Movimientos de una tarjeta en un intervalo  (tarjeta)");
        System.out.println("  4. ¿Tenía permiso una persona en una puerta?   (autorización)");
        System.out.println("  5. ¿Se podía ir de un módulo a otro a tiempo?  (recorrido)");
        Map<String, Object> pregunta = new LinkedHashMap<>();
        switch (leer("Elige el tipo: ")) {
            case "1" -> {
                pregunta.put("tipo", "ubicacion");
                pregunta.put("persona", leer("Tarjeta de la persona (ej. IV-07): "));
                pregunta.put("hora", leerHora("Hora UTC (ej. 01:20:33): "));
                String modulo = leer("Módulo a comprobar (Enter para no indicar): ");
                if (!modulo.isEmpty()) pregunta.put("modulo", modulo);
            }
            case "2" -> {
                pregunta.put("tipo", "ocupantes");
                pregunta.put("modulo", leer("Módulo (ej. GEN): "));
                pregunta.put("desde", leerHora("Desde, UTC (ej. 01:00): "));
                pregunta.put("hasta", leerHora("Hasta, UTC (ej. 02:00): "));
            }
            case "3" -> {
                pregunta.put("tipo", "tarjeta");
                pregunta.put("tarjeta", leer("Tarjeta (ej. IV-07): "));
                pregunta.put("desde", leerHora("Desde, UTC (ej. 00:00): "));
                pregunta.put("hasta", leerHora("Hasta, UTC (ej. 03:00): "));
            }
            case "4" -> {
                pregunta.put("tipo", "autorizacion");
                pregunta.put("persona", leer("Tarjeta de la persona (ej. IV-07): "));
                pregunta.put("puerta", leer("Puerta (ej. P4): "));
            }
            case "5" -> {
                pregunta.put("tipo", "recorrido");
                pregunta.put("origen", leer("Módulo de origen (ej. DOR): "));
                pregunta.put("destino", leer("Módulo de destino (ej. GEN): "));
                try {
                    pregunta.put("segundos", Integer.parseInt(leer("Segundos disponibles (ej. 600): ")));
                } catch (NumberFormatException e) {
                    System.out.println("Los segundos deben ser un número entero.");
                    return;
                }
            }
            default -> {
                System.out.println("Opción no válida.");
                return;
            }
        }
        boolean conAlertas = leer("¿Avisarte si llega evidencia que cambie la respuesta? (s/n): ").toLowerCase().startsWith("s");

        System.out.println("Consultando a Prolog...");
        Consulta c = consultas.consultar(investigador, Json.escribir(pregunta), conAlertas).get(120, TimeUnit.SECONDS);
        mostrar(c);
    }

    private void verConsultas() throws SQLException {
        List<Consulta> lista = consultas.historial(investigador);
        if (lista.isEmpty()) {
            System.out.println("Todavía no has hecho consultas.");
            return;
        }
        for (Consulta c : lista) {
            mostrar(c);
        }
    }

    private void verAlertas() throws SQLException {
        List<Alerta> pendientes = alertas.alertasDe(investigador, true);
        if (pendientes.isEmpty()) {
            System.out.println("No tienes alertas pendientes.");
            return;
        }
        for (Alerta a : pendientes) {
            System.out.println("ALERTA #" + a.id() + " (consulta " + a.idConsulta() + ", versión "
                + a.versionAnterior() + " -> " + a.versionNueva() + "): " + a.mensaje());
            alertas.marcarEntregada(a.id());
        }
    }

    private void actualizarEvidencia() throws ConsultaException {
        System.out.println("Ejecutando Haskell...");
        ActualizadorEvidencia.Resultado r = actualizador.actualizar();
        if (r.esNueva()) {
            System.out.println("Hay evidencia nueva: versión " + r.version().numero()
                + ". Si pediste alertas, se están reevaluando (míralas en la opción 3).");
        } else {
            System.out.println("Sin cambios: sigue la versión " + r.version().numero() + ".");
        }
    }

    private void simuladorJulia() throws IOException {
        if (simulador.activo()) {
            simulador.detener();
            System.out.println("Simulador detenido. Lo que alcanzó a enviar ya quedó guardado.");
        } else {
            simulador.iniciar(2);
            System.out.println("Simulador iniciado: una lectura cada 2 segundos. Se ve en 'Ver el estado' y su registro está en "
                + simulador.registro());
            System.out.println("La primera vez Julia puede tardar en arrancar; si no llegan lecturas, revisa ese registro.");
        }
    }

    private void verEstado() {
        VersionEvidencia v = gestor.actual();
        System.out.println("Versión de evidencia actual: " + v.numero() + " (" + gestor.todas().size() + " en total)");
        System.out.println("Huella SHA-256: " + v.hashSha256());
        System.out.println("Investigador: " + investigador.nombre());
        System.out.println("Lecturas en vivo (" + recepcion.archivo().getFileName() + "): " + recepcion.resumen()
            + (simulador.activo() ? " · simulador de Julia ACTIVO" : " · simulador de Julia detenido"));
        System.out.println("C5 y C6 disponibles en las opciones 7 a 10.");
    }

    private void opcionCustodia(int opcion) {
        try {
            if (opcion == 10) {
                try (Connection c = ConexionBD.obtenerConexion()) {
                    c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
                    c.setReadOnly(true); c.setAutoCommit(false);
                    Path destino = buscarRaiz().resolve("informes").resolve("informe-" + java.util.UUID.randomUUID() + ".html");
                    System.out.println("Informe: " + new Informe().generar(c, destino)); c.commit();
                }
                return;
            }
            long id = Long.parseLong(leer("Número de consulta C4: "));
            String[] enlace = custodia.enlace(id, investigador.id());
            var servicio = custodia.custodia();
            if (opcion == 7) {
                var original = servicio.consultar(enlace[1]);
                System.out.println("Original íntegro: " + original.id() + " | " + original.autor() + " | " + original.fecha());
                for (var r : servicio.correcciones(original.id())) System.out.println("Corrección íntegra: " + r.id() + " | " + r.autor() + " | " + r.motivo());
            } else if (opcion == 8) {
                Path archivo = Path.of(leer("Ruta del archivo corregido: "));
                String motivo = leer("Motivo de la corrección: ");
                System.out.println("Corrección archivada (no modifica Haskell): " + servicio.corregir(enlace[1], Files.readAllBytes(archivo), investigador.nombre(), motivo));
            } else {
                var r = servicio.reconstruir(enlace[0], custodia::repetir);
                System.out.println("Respuesta idéntica byte a byte: " + r.identica());
                System.out.println(new String(r.respuestaRecalculada(), StandardCharsets.UTF_8));
            }
        } catch (Exception e) { System.out.println("Error de custodia/informes: " + e.getMessage()); }
    }

    private static void mostrar(Consulta c) {
        System.out.println("\nConsulta #" + c.id() + " · " + c.estado() + " · versión de evidencia " + c.numeroVersion());
        System.out.println("  Pregunta:  " + c.pregunta());
        if (c.respuesta() != null) {
            System.out.println("  Respuesta: " + c.respuesta().estado().toUpperCase());
            System.out.println("  Por qué:   " + c.respuesta().justificacion());
            System.out.println("  Evidencia citada: " + c.respuesta().evidencia().size() + " registro(s)");
        } else if (c.error() != null) {
            System.out.println("  Error:     " + c.error());
        }
    }

    // ------------------------------------------------------------- ayudas

    /** Escribe una pregunta y devuelve lo que se teclea (null si se acabó la entrada). */
    private String leer(String texto) {
        System.out.print(texto);
        return teclado.hasNextLine() ? teclado.nextLine().trim() : null;
    }

    /**
     * Pide una hora y la convierte al formato que usa el sistema (AAAA-MM-DDTHH:MM:SSZ).
     * Se puede escribir solo "01:20" o "01:20:33" (se asume el día del caso, 2041-06-14),
     * o con fecha: "2026-12-02 20:15" / "2026-12-02T20:15:03Z".
     */
    private String leerHora(String texto) {
        String t = leer(texto);
        if (t == null) {
            throw new IllegalArgumentException("No se escribió la hora.");
        }
        java.util.regex.Matcher m = FORMATO_HORA.matcher(t);
        if (!m.matches()) {
            throw new IllegalArgumentException("Hora no válida: '" + t + "'. Escribe, por ejemplo, 01:20 o 2026-12-02 20:15.");
        }
        String dia = m.group(1) != null ? m.group(1) : DIA_DEL_CASO;
        String segundos = m.group(4) != null ? m.group(4) : "00";
        try {
            java.time.LocalDate.parse(dia);
            java.time.LocalTime.parse(m.group(2) + ":" + m.group(3) + ":" + segundos);
        } catch (java.time.DateTimeException e) {
            throw new IllegalArgumentException("Fecha u hora imposible: '" + t + "'.");
        }
        return dia + "T" + m.group(2) + ":" + m.group(3) + ":" + segundos + "Z";
    }

    /** Comprueba que hay conexión y que existen las tablas de C4; si no, dice qué falta. */
    private static void comprobarBaseDeDatos() {
        try (Connection c = ConexionBD.obtenerConexion(); Statement st = c.createStatement()) {
            st.executeQuery("SELECT 1 FROM c4_consulta LIMIT 1").close();
            st.executeQuery("SELECT 1 FROM c5_enlace LIMIT 1").close();
        } catch (SQLException e) {
            String causa = e.getMessage();
            if (causa != null && (causa.contains("doesn't exist") || causa.contains("Unknown database"))) {
                throw new IllegalStateException("Falta preparar la base de datos. En MySQL Workbench ejecuta, en este orden, "
                    + "db/database.sql, db/c4_concurrencia.sql, custodia-java/sql/custodia.sql y db/c5_integracion.sql. (" + causa + ")", e);
            }
            throw new IllegalStateException("No pude conectar con MySQL. ¿Está encendido, y son correctos el usuario y la "
                + "clave de config/config.properties? (" + causa + ")", e);
        }
    }

    /** La carpeta del proyecto: la que contiene haskell/ y prolog/ (sea java/ o la raíz el lugar de ejecución). */
    private static Path buscarRaiz() {
        for (String candidato : new String[] {".", ".."}) {
            Path p = Path.of(candidato).toAbsolutePath().normalize();
            if (Files.isDirectory(p.resolve("haskell")) && Files.isDirectory(p.resolve("prolog"))) {
                return p;
            }
        }
        throw new IllegalStateException("No encontré las carpetas haskell/ y prolog/. Ejecuta el programa con iniciar.bat.");
    }
}
