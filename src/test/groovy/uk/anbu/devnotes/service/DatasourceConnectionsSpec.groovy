package uk.anbu.devnotes.service

import spock.lang.Specification

import java.sql.DriverManager

class DatasourceConnectionsSpec extends Specification {

    static final String URL = "jdbc:h2:mem:readonly;DB_CLOSE_DELAY=-1"

    def setup() {
        execute("DROP TABLE IF EXISTS item")
        execute("CREATE TABLE item (id INT)")
    }

    private static void execute(String sql) {
        DriverManager.getConnection(URL, "sa", "").withCloseable { it.createStatement().execute(sql) }
    }

    private static int count() {
        DriverManager.getConnection(URL, "sa", "").withCloseable {
            def rows = it.createStatement().executeQuery("SELECT COUNT(*) FROM item")
            rows.next()
            rows.getInt(1)
        }
    }

    def "a write is kept only when neither the datasource nor the caller is read only"() {
        given:
        def config = new ConfigService.DataSourceConfig("db", URL, "sa", "", readOnly)

        when:
        DatasourceConnections.run(config, forced, {
            it.createStatement().executeUpdate("INSERT INTO item VALUES (1)")
        } as DatasourceConnections.Work)

        then:
        count() == kept

        where:
        readOnly | forced | kept
        null     | false  | 0
        true     | false  | 0
        false    | false  | 1
        false    | true   | 0
    }
}
