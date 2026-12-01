package halley7.concurrencia;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Entrega una conexión JDBC NUEVA cada vez que se pide (nunca se comparte entre hilos).
 * Normalmente es ConexionBD::obtenerConexion; las pruebas pueden darle otra base.
 */
@FunctionalInterface
public interface Conexiones {
    Connection abrir() throws SQLException;
}
