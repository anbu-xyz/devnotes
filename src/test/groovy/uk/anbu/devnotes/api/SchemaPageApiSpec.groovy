package uk.anbu.devnotes.api

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication
import uk.anbu.devnotes.service.EditLockService

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

/** The schema page API, over HTTP against the whole application and two "environments" in H2. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class SchemaPageApiSpec extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-schema-api")
    static final String DEV = "jdbc:h2:mem:schemadev;DB_CLOSE_DELAY=-1"
    static final String UAT = "jdbc:h2:mem:schemauat;DB_CLOSE_DELAY=-1"

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        Files.createDirectories(DOCS.resolve("config"))
        Files.writeString(DOCS.resolve("config/datasource.yaml"),
                "dev:\n  url: \"$DEV\"\n  username: sa\n  password: \"\"\n"
                        + "uat:\n  url: \"$UAT\"\n  username: sa\n  password: \"\"\n")
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    @Autowired
    EditLockService editLockService

    def setup() {
        environment(DEV, "inst-dev")
        environment(UAT, "inst-uat-01")
        Files.deleteIfExists(page())
    }

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    private static void sql(String url, String... statements) {
        DriverManager.getConnection(url, "sa", "").withCloseable { connection ->
            statements.each { connection.createStatement().execute(it) }
        }
    }

    private static void environment(String url, String schema) {
        def s = "\"$schema\""
        sql(url, "DROP ALL OBJECTS",
                "CREATE SCHEMA $s",
                // a schema that the LIKE wildcard '-'/'_' must not drag in
                "CREATE SCHEMA \"other\"",
                "CREATE TABLE \"other\".noise (id INT)",
                "CREATE SEQUENCE ${s}.ids",
                "CREATE TABLE ${s}.issuer (id INT PRIMARY KEY, code VARCHAR(10) NOT NULL)",
                "CREATE TABLE ${s}.instrument (id INT DEFAULT NEXT VALUE FOR ${s}.ids PRIMARY KEY, "
                        + "issuer_id INT NOT NULL, kind VARCHAR(3) DEFAULT 'EQU', isin VARCHAR(12), "
                        + "FOREIGN KEY (issuer_id) REFERENCES ${s}.issuer(id))",
                "CREATE UNIQUE INDEX instrument_isin ON ${s}.instrument(isin)",
                "COMMENT ON COLUMN ${s}.instrument.isin IS 'International identifier'",
                "CREATE VIEW ${s}.equity AS SELECT id, isin FROM ${s}.instrument WHERE kind = 'EQU'")
    }

    private static Path page() {
        DOCS.resolve("database/instrument.md")
    }

    private HttpResponse<String> call(String method, String path, Object body = null) {
        def request = HttpRequest.newBuilder(URI.create("http://localhost:$port/api/v1/database$path"))
        def publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(new ObjectMapper().writeValueAsString(body))
        request.header("Content-Type", "application/json").method(method, publisher)
        HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private static Object json(HttpResponse<String> response) {
        new ObjectMapper().readValue(response.body(), Object)
    }

    private HttpResponse<String> create() {
        call("POST", "/schema-pages", [name: "instrument", datasource: "dev", schema: "inst-dev"])
    }

    def "datasources and schemas can be listed"() {
        expect:
        json(call("GET", "/datasources")) == ["dev", "uat"]
        json(call("GET", "/datasources/uat/schemas")).containsAll(["inst-uat-01", "other"])
        call("GET", "/datasources/nope/schemas").statusCode() == 404
    }

    def "a page is created from a live schema, with its keys and indexes"() {
        when:
        def response = create()
        def content = Files.readString(page())
        def tables = json(call("GET", "/schema-pages/instrument")).tables.collectEntries { [it.table.name, it] }

        then:
        response.statusCode() == 201
        content.startsWith("---\ntype: database-schema\nschema: instrument\nsources:\n  - dev/inst-dev\n---\n")
        tables.keySet() == ["equity", "instrument", "issuer"] as Set
        tables.equity.table.type == "view"
        with(tables.instrument) {
            table.datasource == "dev"
            table.schema == "inst-dev"
            it["primary-key"] == ["id"]
            it["foreign-keys"][0].columns == ["issuer_id"]
            it["foreign-keys"][0].references == [table: "issuer", columns: ["id"]]
            indexes.any { it.columns == ["isin"] && it.unique }
            columns.issuer_id.nullable == false
            columns.id.default.toUpperCase().contains("NEXT VALUE FOR")
            !columns.id.default.contains("inst-dev")
            columns.isin.description == "International identifier"
            columns.kind.default == "'EQU'"
        }
        json(call("GET", "/schema-pages"))*.name == ["instrument"]
        json(call("GET", "/schema-pages/instrument?table=ISSUER")).tables*.table*.name == ["issuer"]
    }

    def "names are required, exact and not overwritten"() {
        expect:
        call("POST", "/schema-pages", [name: "instrument", datasource: "dev"]).statusCode() == 400
        call("POST", "/schema-pages", [name: "../x", datasource: "dev", schema: "inst-dev"]).statusCode() == 400
        call("POST", "/schema-pages", [name: "instrument", datasource: "dev", schema: "INST-DEV"]).statusCode() == 404
        create().statusCode() == 201
        create().statusCode() == 409
        call("GET", "/schema-pages/missing").statusCode() == 404
        call("GET", "/schema-pages/instrument?table=nope").statusCode() == 404
    }

    def "another environment with the same structure is in sync"() {
        given:
        create()

        expect:
        call("GET", "/schema-pages/instrument/diff?datasource=uat").statusCode() == 400

        when:
        def added = call("POST", "/schema-pages/instrument/sources", [datasource: "uat", schema: "inst-uat-01"])
        def diff = json(call("GET", "/schema-pages/instrument/diff?datasource=uat"))

        then:
        added.statusCode() == 200
        json(added).sources == [[datasource: "dev", schema: "inst-dev"], [datasource: "uat", schema: "inst-uat-01"]]
        diff.inSync
    }

    def "sync applies the changes and keeps what people wrote"() {
        given:
        create()
        call("POST", "/schema-pages/instrument/sources", [datasource: "uat", schema: "inst-uat-01"])
        Files.writeString(page(), Files.readString(page()).replace("# instrument schema",
                "# instrument schema\n\nMy own notes."))
        def noted = call("PATCH", "/schema-pages/instrument/tables/instrument", [
                description: "Traded things",
                columns    : [kind: [description: "Kind of thing\n```\nfenced", values: [EQU: "Equity", "1": "true"]],
                              isin: [description: "The ISIN"]]])
        call("PATCH", "/schema-pages/instrument/tables/issuer", [columns: [code: [description: "Short code"]]])

        def s = '"inst-uat-01"'
        sql(UAT, "DROP VIEW ${s}.equity",
                "ALTER TABLE ${s}.issuer DROP COLUMN code",
                "ALTER TABLE ${s}.instrument ALTER COLUMN isin VARCHAR(20)",
                "CREATE TABLE ${s}.currency (code CHAR(3) PRIMARY KEY)",
                "CREATE TABLE ${s}.zone (id INT)")

        when:
        def diff = json(call("GET", "/schema-pages/instrument/diff?datasource=uat"))
        def synced = json(call("POST", "/schema-pages/instrument/sync", [datasource: "uat"]))
        def content = Files.readString(page())
        def read = json(call("GET", "/schema-pages/instrument")).tables
        def instrument = read.find { it.table.name == "instrument" }

        then:
        noted.statusCode() == 200
        !diff.inSync
        diff.addedTables == ["currency", "zone"]
        diff.removedTables == ["equity"]
        diff.changedTables*.table == ["instrument", "issuer"]
        diff.changedTables[0].changes*.field == ["h2-type"]
        diff.changedTables[1].removedColumns == ["code"]

        and:
        synced.removedDescriptions == [[table: "issuer", column: "code", description: "Short code", values: null]]
        content.contains("My own notes.")
        read*.table*.name == ["currency", "instrument", "issuer", "zone"]
        instrument.table.description == "Traded things"
        instrument.table.datasource == "dev"
        instrument.columns.isin.description == "The ISIN"
        instrument.columns.isin["h2-type"].contains("20")
        instrument.columns.kind.description == "Kind of thing\n```\nfenced"
        instrument.columns.kind.values == [EQU: "Equity", "1": "true"]
        json(call("GET", "/schema-pages/instrument/diff?datasource=uat")).inSync
    }

    def "the rendered page shows the keys and is checked against its own schema"() {
        given:
        create()
        def app = "http://localhost:$port"

        when:
        def html = org.jsoup.Jsoup.parse(HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("$app/markdownViewer?filename=database/instrument.md")).build(),
                HttpResponse.BodyHandlers.ofString()).body())
        def block = html.select(".database-metadata-block")
                .find { it.select(".db-meta-table-name").text().endsWith(" instrument") }
        def form = [datasource : "dev",
                    yamlContent: block.selectFirst("input[name=yamlContent]").attr("value")]
                .collect { k, v -> k + "=" + URLEncoder.encode(v, "UTF-8") }.join("&")
        def check = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("$app/database-metadata/check"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                HttpResponse.BodyHandlers.ofString()).body()

        then:
        block.text().contains("PK")
        block.text().contains("FK -> issuer(id)")
        block.text().contains("Indexes:")
        check.contains("4 column(s) match")
    }

    def "the metadata screen does not replace a schema page"() {
        given:
        create()
        def before = Files.readString(page())

        when:
        def response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:$port/database/fetch-metadata"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "configName=dev&targetName=instrument&schema=inst-dev")).build(),
                HttpResponse.BodyHandlers.ofString())

        then:
        response.statusCode() == 500
        response.body().contains("is a schema page")
        Files.readString(page()) == before
    }

    def "a page open in the editor, or with an unreadable block, is not written"() {
        given:
        create()
        editLockService.tryAcquireLock("database/instrument.md", "editor", false)

        expect:
        call("PATCH", "/schema-pages/instrument/tables/issuer", [description: "x"]).statusCode() == 409

        when:
        editLockService.releaseLock("database/instrument.md", "editor")
        Files.writeString(page(), Files.readString(page()) + "\n```database-metadata\ntable: [\n```\n")

        then:
        call("POST", "/schema-pages/instrument/sync", [datasource: "dev"]).statusCode() == 422
    }
}
