package uk.anbu.devnotes.service;

import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Opens the JDBC connections for the configured datasources. */
@Slf4j
public final class DatasourceConnections {

    private DatasourceConnections() {
    }

    @FunctionalInterface
    public interface Work<T, E extends Exception> {
        T apply(Connection connection) throws E;
    }

    /**
     * Runs the work on a new connection and closes it afterwards. When the datasource is read only, or
     * the caller asks for it, the connection is marked read only and whatever the work does is rolled
     * back. Some drivers ignore the mark, and statements that commit on their own, such as DDL, are not
     * undone, so a read-only database user is the only guarantee.
     */
    public static <T, E extends Exception> T run(ConfigService.DataSourceConfig config, boolean forceReadOnly,
                                                 Work<T, E> work) throws SQLException, E {
        try (var connection = DriverManager.getConnection(config.url(), config.username(), config.password())) {
            if (!forceReadOnly && !config.readOnly()) {
                return work.apply(connection);
            }
            try {
                connection.setReadOnly(true);
            } catch (SQLException e) {
                log.debug("The driver does not support read-only connections", e);
            }
            connection.setAutoCommit(false);
            try {
                return work.apply(connection);
            } finally {
                connection.rollback();
            }
        }
    }
}
