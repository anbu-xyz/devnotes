package uk.anbu.devnotes.scripting;

import groovy.lang.Closure;
import groovy.sql.Sql;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.DatasourceConnections;
import uk.anbu.devnotes.service.EncryptionService;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The {@code globalConfig} variable of a Groovy script. Settings are read when asked for, so changes
 * made on the configuration page apply at once. Passwords are never handed out.
 */
public class GlobalConfig {

    private static final Pattern URL_PASSWORD = Pattern.compile("(?i)((?:password|pwd)=)[^&;]*");
    private static final Pattern URL_CREDENTIALS = Pattern.compile("([:/@])([^:/@]+)/[^/@]+@|(//[^:/@]+):[^/@]+@");

    private final ConfigService configService;

    GlobalConfig(ConfigService configService) {
        this.configService = configService;
    }

    public String getDocsDirectory() {
        return configService.getDocsDirectory();
    }

    public int getSqlMaxRows() {
        return configService.getSqlMaxRows();
    }

    /** Null when none is set. */
    public String getChromeDriverLocation() {
        return configService.getChromeDriverLocation().orElse(null);
    }

    public List<String> getDatasourceNames() {
        return configService.getDataSources().keySet().stream().sorted().toList();
    }

    public DatasourceInfo datasource(String name) {
        var config = config(name);
        return new DatasourceInfo(name, withoutPassword(config.url()), config.username(), config.readOnly());
    }

    /**
     * Runs the closure with a new JDBC connection, which is closed afterwards. On a read-only
     * datasource whatever it changes is rolled back.
     */
    public Object withConnection(String name, Closure<?> work) throws SQLException {
        return open(name, work::call);
    }

    /** As {@link #withConnection}, with a {@code groovy.sql.Sql} over the connection. */
    public Object withSql(String name, Closure<?> work) throws SQLException {
        return open(name, connection -> work.call(new Sql(connection)));
    }

    private Object open(String name, Function<Connection, Object> work) throws SQLException {
        var config = config(name);
        if (EncryptionService.isEncrypted(config.password()) && !configService.isEncryptionKeySet()) {
            throw new IllegalStateException("Datasource " + name + " has an encrypted password. "
                    + "Enter the encryption key at /config/encryption-key first.");
        }
        return DatasourceConnections.<Object, RuntimeException>run(config, false,
                connection -> work.apply(config.readOnly() ? guarded(connection) : connection));
    }

    private ConfigService.DataSourceConfig config(String name) {
        var config = configService.getDataSourceConfig(name);
        if (config == null) {
            throw new IllegalArgumentException("No datasource named " + name + ". Configured: "
                    + String.join(", ", getDatasourceNames()));
        }
        return config;
    }

    /** Stops a script from keeping changes by the connection's own methods. */
    private static Connection guarded(Connection connection) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    var forbidden = switch (method.getName()) {
                        case "commit" -> true;
                        case "setAutoCommit" -> Boolean.TRUE.equals(args[0]);
                        case "setReadOnly" -> Boolean.FALSE.equals(args[0]);
                        default -> false;
                    };
                    if (forbidden) {
                        throw new SQLException("This datasource is read only");
                    }
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private static String withoutPassword(String url) {
        var masked = URL_PASSWORD.matcher(url).replaceAll("$1***");
        return URL_CREDENTIALS.matcher(masked).replaceAll(match -> match.group(3) != null
                ? match.group(3) + ":***@"
                : match.group(1) + match.group(2) + "/***@");
    }
}
