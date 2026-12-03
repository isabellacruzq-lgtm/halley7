package halley7.concurrencia;

import halley7.config.Configuracion;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

/**
 * Ayuda para las pruebas que usan MySQL.
 *
 * Las pruebas NO tocan la base real "halley7": crean su propia base "halley7_test_c4"
 * (con las tablas de db/c4_concurrencia.sql) y la vacían antes de cada prueba.
 * Necesitan MySQL encendido y config/config.properties con un usuario que pueda crear bases.
 */
final class BDPrueba {

    static final String BASE = "halley7_test_c4";

    // Mismos parámetros que halley7.db.ConexionBD
    private static final String PARAMETROS =
        "useUnicode=true&characterEncoding=UTF-8"
      + "&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
      + "&sslMode=DISABLED&allowPublicKeyRetrieval=true";

    private static final Configuracion CONFIG = Configuracion.cargar();
    private static boolean preparada = false;

    private BDPrueba() { }

    static Connection abrir(String base) throws SQLException {
        String esquema = System.getProperty("halley7.test.esquema", "mysql"); // "mariadb" solo si se usa ese driver
        String url = "jdbc:" + esquema + "://" + CONFIG.obtener("bd.host", "localhost")
                   + ":" + CONFIG.obtener("bd.puerto", "3306") + "/" + base
                   + ("mysql".equals(esquema) ? "?" + PARAMETROS : "");
        return DriverManager.getConnection(url, CONFIG.obtener("bd.usuario"), CONFIG.obtener("bd.clave", ""));
    }

    static Conexiones conexiones() {
        return () -> abrir(BASE);
    }

    /** Crea la base de pruebas (una sola vez) y la deja vacía. */
    static synchronized void preparar() throws SQLException, IOException {
        if (!preparada) {
            try (Connection c = abrir(""); Statement st = c.createStatement()) {
                st.execute("CREATE DATABASE IF NOT EXISTS " + BASE + " CHARACTER SET utf8mb4");
            }
            try (Connection c = abrir(BASE); Statement st = c.createStatement()) {
                // La tabla existente `investigador` (la crea database.sql en la base real).
                st.execute("CREATE TABLE IF NOT EXISTS investigador ("
                         + "id_investigador INT NOT NULL AUTO_INCREMENT, nombre VARCHAR(80) NOT NULL, "
                         + "agencia VARCHAR(80) NULL, PRIMARY KEY (id_investigador)) ENGINE=InnoDB");
                // El script real de C4: así se comprueba también que el SQL funciona.
                for (String sentencia : sentenciasDe(rutaScript())) {
                    st.execute(sentencia);
                }
            }
            preparada = true;
        }
        limpiar();
    }

    static void limpiar() throws SQLException {
        try (Connection c = abrir(BASE); Statement st = c.createStatement()) {
            st.execute("DELETE FROM c4_alerta");
            st.execute("DELETE FROM c4_consulta");
            st.execute("DELETE FROM c4_version_evidencia");
            st.execute("DELETE FROM investigador");
        }
    }

    static Investigador nuevoInvestigador(String prefijo) throws SQLException {
        return new InvestigadorRepository(conexiones()).crear(prefijo + "-" + UUID.randomUUID().toString().substring(0, 6), "Prueba");
    }

    private static Path rutaScript() {
        for (String candidato : new String[] {"../db/c4_concurrencia.sql", "db/c4_concurrencia.sql"}) {
            if (Files.isRegularFile(Path.of(candidato))) return Path.of(candidato);
        }
        throw new IllegalStateException("No encontré db/c4_concurrencia.sql");
    }

    /** Separa el script en sentencias: quita comentarios (--) y la línea USE, y corta en ';'. */
    private static java.util.List<String> sentenciasDe(Path script) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String linea : Files.readAllLines(script, StandardCharsets.UTF_8)) {
            String t = linea.trim();
            if (t.startsWith("--") || t.toUpperCase().startsWith("USE ")) continue;
            sb.append(linea).append('\n');
        }
        java.util.List<String> lista = new java.util.ArrayList<>();
        for (String s : sb.toString().split(";")) {
            if (!s.isBlank()) lista.add(s.trim());
        }
        return lista;
    }
}
