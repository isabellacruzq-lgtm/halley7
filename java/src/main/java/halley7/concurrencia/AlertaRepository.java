package halley7.concurrencia;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Guarda y recupera alertas (tabla c4_alerta). Cada método usa su propia conexión. */
public final class AlertaRepository {

    private static final int CODIGO_DUPLICADO = 1062; // "Duplicate entry" en MySQL/MariaDB

    private static final String COLUMNAS =
        "id_alerta, id_consulta, id_investigador, version_anterior, version_nueva, mensaje, "
      + "respuesta_nueva_json, estado, fecha_creacion, fecha_entrega";

    private final Conexiones conexiones;

    public AlertaRepository(Conexiones conexiones) {
        this.conexiones = conexiones;
    }

    /**
     * Guarda la alerta. Devuelve vacío si ya existía una alerta para esa consulta
     * y esa versión (la restricción UNIQUE de la base impide duplicados, incluso
     * si dos hilos intentan crearla al mismo tiempo).
     */
    public Optional<Alerta> crear(long idConsulta, int idInvestigador, int versionAnterior, int versionNueva,
                                  String mensaje, String respuestaNuevaJson) throws SQLException {
        String sql = "INSERT INTO c4_alerta (id_consulta, id_investigador, version_anterior, version_nueva, "
                   + "mensaje, respuesta_nueva_json) VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection c = conexiones.abrir();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, idConsulta);
            ps.setInt(2, idInvestigador);
            ps.setInt(3, versionAnterior);
            ps.setInt(4, versionNueva);
            ps.setString(5, mensaje.length() > 300 ? mensaje.substring(0, 300) : mensaje);
            ps.setString(6, respuestaNuevaJson);
            ps.executeUpdate();
            try (ResultSet claves = ps.getGeneratedKeys()) {
                claves.next();
                return buscar(claves.getLong(1));
            }
        } catch (SQLIntegrityConstraintViolationException e) {
            if (e.getErrorCode() == CODIGO_DUPLICADO) {
                return Optional.empty(); // ya existía esa alerta
            }
            throw e; // cualquier otro problema (clave foránea, etc.) sí es un error
        }
    }

    public Optional<Alerta> buscar(long id) throws SQLException {
        try (Connection c = conexiones.abrir();
             PreparedStatement ps = c.prepareStatement("SELECT " + COLUMNAS + " FROM c4_alerta WHERE id_alerta = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(leer(rs)) : Optional.empty();
            }
        }
    }

    /** Alertas de un investigador (todas, o solo las que todavía no ha visto). */
    public List<Alerta> listarPorInvestigador(int idInvestigador, boolean soloPendientes) throws SQLException {
        String sql = "SELECT " + COLUMNAS + " FROM c4_alerta WHERE id_investigador = ?"
                   + (soloPendientes ? " AND estado = 'PENDIENTE'" : "") + " ORDER BY id_alerta";
        List<Alerta> lista = new ArrayList<>();
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, idInvestigador);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(leer(rs));
                }
            }
        }
        return lista;
    }

    public List<Alerta> listarPorConsulta(long idConsulta) throws SQLException {
        String sql = "SELECT " + COLUMNAS + " FROM c4_alerta WHERE id_consulta = ? ORDER BY id_alerta";
        List<Alerta> lista = new ArrayList<>();
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idConsulta);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    lista.add(leer(rs));
                }
            }
        }
        return lista;
    }

    /**
     * Respuesta con la que hay que comparar al reevaluar: la de la última alerta
     * de esa consulta, o vacío si nunca hubo alerta (entonces se usa la respuesta original).
     */
    public Optional<String> ultimaRespuestaAlertada(long idConsulta) throws SQLException {
        String sql = "SELECT respuesta_nueva_json FROM c4_alerta WHERE id_consulta = ? "
                   + "ORDER BY version_nueva DESC LIMIT 1";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idConsulta);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    /** Número de la última versión sobre la que ya se alertó (0 si nunca). */
    public int ultimaVersionAlertada(long idConsulta) throws SQLException {
        String sql = "SELECT COALESCE(MAX(version_nueva), 0) FROM c4_alerta WHERE id_consulta = ?";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idConsulta);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public boolean marcarEntregada(long idAlerta) throws SQLException {
        String sql = "UPDATE c4_alerta SET estado = 'ENTREGADA', fecha_entrega = CURRENT_TIMESTAMP(3) "
                   + "WHERE id_alerta = ? AND estado = 'PENDIENTE'";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setLong(1, idAlerta);
            return ps.executeUpdate() > 0;
        }
    }

    private static Alerta leer(ResultSet rs) throws SQLException {
        Timestamp entrega = rs.getTimestamp("fecha_entrega");
        return new Alerta(
            rs.getLong("id_alerta"), rs.getLong("id_consulta"), rs.getInt("id_investigador"),
            rs.getInt("version_anterior"), rs.getInt("version_nueva"), rs.getString("mensaje"),
            rs.getString("respuesta_nueva_json"), Alerta.Estado.valueOf(rs.getString("estado")),
            rs.getTimestamp("fecha_creacion").toInstant(), entrega == null ? null : entrega.toInstant());
    }
}
