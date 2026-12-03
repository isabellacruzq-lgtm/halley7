package halley7.concurrencia;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

/** Lee y crea investigadores en la tabla `investigador` (ya existente). */
public final class InvestigadorRepository {

    private final Conexiones conexiones;

    public InvestigadorRepository(Conexiones conexiones) {
        this.conexiones = conexiones;
    }

    public Investigador crear(String nombre, String agencia) throws SQLException {
        String sql = "INSERT INTO investigador (nombre, agencia) VALUES (?, ?)";
        try (Connection c = conexiones.abrir();
             PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, nombre);
            ps.setString(2, agencia);
            ps.executeUpdate();
            try (ResultSet claves = ps.getGeneratedKeys()) {
                claves.next();
                return new Investigador(claves.getInt(1), nombre);
            }
        }
    }

    /** Devuelve el investigador con ese nombre; si no existe, lo crea. Así no se repite en cada arranque. */
    public Investigador buscarOCrear(String nombre, String agencia) throws SQLException {
        String sql = "SELECT id_investigador FROM investigador WHERE nombre = ? ORDER BY id_investigador LIMIT 1";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, nombre);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new Investigador(rs.getInt(1), nombre);
                }
            }
        }
        return crear(nombre, agencia);
    }

    public Optional<Investigador> buscar(int id) throws SQLException {
        String sql = "SELECT id_investigador, nombre FROM investigador WHERE id_investigador = ?";
        try (Connection c = conexiones.abrir(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(new Investigador(rs.getInt(1), rs.getString(2))) : Optional.empty();
            }
        }
    }
}
