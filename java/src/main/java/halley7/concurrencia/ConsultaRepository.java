package halley7.concurrencia;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Guarda y recupera consultas (tabla c4_consulta) y las versiones de evidencia
 * (tabla c4_version_evidencia). Cada método abre y cierra SU PROPIA conexión,
 * por eso es seguro usarlo desde varios hilos a la vez.
 */
public final class ConsultaRepository {

    private static final String COLUMNAS =
        "id_consulta, id_investigador, pregunta_json, estado, numero_version, respuesta_json, "
      + "mensaje_error, alertas_activas, fecha_solicitud, fecha_fin";

    private static final int CODIGO_DEADLOCK = 1213;
    private static final int INTENTOS_DEADLOCK = 5;

    private final Conexiones conexiones;

    public ConsultaRepository(Conexiones conexiones) {
        this.conexiones = conexiones;
    }

    /** Guarda la versión si no existía. Si existe con otro contenido, falla (nunca se reescribe). */
    public void registrarVersion(VersionEvidencia v) throws SQLException {
        // Varios hilos pueden registrar la MISMA versión a la vez. MySQL 8 a veces resuelve ese choque
        // abortando a uno con "Deadlock found" (error 1213). No es un fallo real: se reintenta y listo.
        for (int intento = 1; ; intento++) {
            try {
                registrarUnaVez(v);
                return;
            } catch (SQLException e) {
                boolean deadlock = e.getErrorCode() == CODIGO_DEADLOCK || "40001".equals(e.getSQLState());
                if (!deadlock || intento >= INTENTOS_DEADLOCK) {
                    throw e;
                }
                try {
                    Thread.sleep(20L * intento);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private void registrarUnaVez(VersionEvidencia v) throws SQLException {
        try (Connection c = conexiones.abrir()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT hash_sha256 FROM c4_version_evidencia WHERE numero_version = ?")) {
                ps.setInt(1, v.numero());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        if (!rs.getString(1).equals(v.hashSha256())) {
                            throw new IllegalStateException("La versión " + v.numero()
                                + " ya existe en la base con otro contenido.");
                        }
                        return;
                    }
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO c4_version_evidencia (numero_version, ruta_archivo, hash_sha256) VALUES (?, ?, ?)")) {
                ps.setInt(1, v.numero());
                ps.setString(2, v.archivo().toString());
                ps.setString(3, v.hashSha256());
                ps.executeUpdate();
            } catch (java.sql.SQLIntegrityConstraintViolationException duplicada) {
                // Otro hilo la registró justo ahora: está bien.
            }
        }
    }

    /** Número de la última versión registrada en la base (0 si todavía no hay ninguna). */
    public int ultimaVersionRegistrada() throws SQLException {
        try (Connection c = conexiones.abrir();
             PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(numero_version), 0) FROM c4_version_evidencia");
             ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getInt(1);
        }
    }

    /** Crea la consulta en estado PENDIENTE y devuelve su id. */
    public long crear(int idInvestigador, String pregunta, int numeroVersion, boolean alertas) throws SQLException {
        String sql = "INSERT INTO c4_consulta (id_investigador, pregunta_json, numero_version, alertas_activas) "
                   + "VALUES (?, ?, ?, ?)";
        try (Connection c = conexiones.abrir();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, idInvestigador);
            ps.setString(2, pregunta);
            ps.setInt(3, numeroVersion);
            ps.setBoolean(4, alertas);
            ps.executeUpdate();
            try (ResultSet claves = ps.getGeneratedKeys()) {
                claves.next();
                return claves.getLong(1);
            }
        }
    }

    public void marcarEnCurso(long id) throws SQLException {
        actualizar("UPDATE c4_consulta SET estado = 'EN_CURSO' WHERE id_consulta = ?", id, null, null);
    }

    public void marcarCompletada(long id, RespuestaConsulta r) throws SQLException {
        String sql = "UPDATE c4_consulta SET estado = 'COMPLETADA', respuesta_json = ?, "
                   + "estado_respuesta = ?, fecha_fin = CURRENT_TIMESTAMP(3) WHERE id_consulta = ?";
        actualizar(sql, id, r.json(), r.estado());
    }

    public void marcarError(long id, String mensaje) throws SQLException {
        String texto = mensaje == null ? "error desconocido" : mensaje;
        if (texto.length() > 500) texto = texto.substring(0, 500);
        String sql = "UPDATE c4_consulta SET estado = 'ERROR', mensaje_error = ?, "
                   + "fecha_fin = CURRENT_TIMESTAMP(3) WHERE id_consulta = ?";
        actualizar(sql, id, texto, null);
    }

    /** Un investigador pide alertas para una consulta que ya hizo. */
    public boolean activarAlertas(long id) throws SQLException {
        try (Connection c = conexiones.abrir();
             PreparedStatement ps = c.prepareStatement(
                 "UPDATE c4_consulta SET alertas_activas = TRUE WHERE id_consulta = ? AND estado = 'COMPLETADA'")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        }
    }

    public Optional<Consulta> buscar(long id) throws SQLException {
        String sql = "SELECT " + COLUMNAS + " FROM c4_consulta WHERE id_consulta = ?";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(leer(rs)) : Optional.empty();
            }
        }
    }

    /** Todas las consultas de un investigador, de la más antigua a la más reciente. */
    public List<Consulta> listarPorInvestigador(int idInvestigador) throws SQLException {
        String sql = "SELECT " + COLUMNAS + " FROM c4_consulta WHERE id_investigador = ? ORDER BY id_consulta";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idInvestigador);
            return leerLista(ps);
        }
    }

    /** Consultas completadas con alertas activas que se respondieron con una versión ANTERIOR a la dada. */
    public List<Consulta> suscritasAnterioresA(int numeroVersion) throws SQLException {
        String sql = "SELECT " + COLUMNAS + " FROM c4_consulta WHERE alertas_activas = TRUE "
                   + "AND estado = 'COMPLETADA' AND numero_version < ? ORDER BY id_consulta";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, numeroVersion);
            return leerLista(ps);
        }
    }

    // ------------------------------------------------------------------

    private void actualizar(String sql, long id, String texto, String estadoRespuesta) throws SQLException {
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            if (texto != null) ps.setString(i++, texto);
            if (estadoRespuesta != null) ps.setString(i++, estadoRespuesta);
            ps.setLong(i, id);
            ps.executeUpdate();
        }
    }

    private static List<Consulta> leerLista(PreparedStatement ps) throws SQLException {
        List<Consulta> lista = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                lista.add(leer(rs));
            }
        }
        return lista;
    }

    private static Consulta leer(ResultSet rs) throws SQLException {
        String json = rs.getString("respuesta_json");
        RespuestaConsulta respuesta = null;
        if (json != null) {
            try {
                respuesta = RespuestaConsulta.desdeJson(json);
            } catch (ConsultaException e) {
                throw new SQLException("La respuesta guardada de la consulta " + rs.getLong("id_consulta")
                    + " no se pudo interpretar: " + e.getMessage(), e);
            }
        }
        Timestamp fin = rs.getTimestamp("fecha_fin");
        return new Consulta(
            rs.getLong("id_consulta"), rs.getInt("id_investigador"), rs.getString("pregunta_json"),
            Consulta.Estado.valueOf(rs.getString("estado")), rs.getInt("numero_version"),
            respuesta, rs.getString("mensaje_error"), rs.getBoolean("alertas_activas"),
            rs.getTimestamp("fecha_solicitud").toInstant(), fin == null ? null : fin.toInstant());
    }
}
