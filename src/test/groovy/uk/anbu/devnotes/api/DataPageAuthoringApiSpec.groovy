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

/** Creating data pages and adding queries to them, over HTTP against the whole application. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class DataPageAuthoringApiSpec extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-authoring")
    static final String URL = "jdbc:h2:mem:authoring;DB_CLOSE_DELAY=-1"

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        Files.createDirectories(DOCS.resolve("config"))
        Files.writeString(DOCS.resolve("config/datasource.yaml"),
                "db:\n  url: \"$URL\"\n  username: sa\n  password: \"\"\n"
                        + "writable:\n  url: \"$URL\"\n  username: sa\n  password: \"\"\n  readOnly: false\n")
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    @Autowired
    EditLockService editLockService

    static final String PAGE = '''---
agent: true
---
# Mine

My notes.

```parameter
status: OPEN
```

- in a list:

  ```data
  name: mine
  source: db
  query: SELECT id FROM trades ORDER BY id
  hide-row-count: true
  ```
'''.replace("\r", "").replace("\n", "\r\n")

    def setupSpec() {
        DriverManager.getConnection(URL, "sa", "").withCloseable {
            def sql = it.createStatement()
            sql.execute("CREATE TABLE trades (id INT, status VARCHAR(10))")
            sql.execute("INSERT INTO trades VALUES (1, 'OPEN'), (2, 'CLOSED')")
        }
    }

    def setup() {
        Files.writeString(DOCS.resolve("mine.md"), PAGE)
        Files.writeString(DOCS.resolve("private.md"), "# Private\n")
    }

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    private HttpResponse<String> call(String method, String path, Object body) {
        def request = HttpRequest.newBuilder(URI.create("http://localhost:$port/api/v1/data-pages$path"))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(new ObjectMapper().writeValueAsString(body)))
        HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private static Object json(HttpResponse<String> response) {
        new ObjectMapper().readValue(response.body(), Object)
    }

    private static Map block(Map changes = [:]) {
        [name      : "by-status", datasource: "db", heading: "By status",
         query     : "SELECT id, status\nFROM trades\nWHERE status = :state;",
         parameters: [state: [value: "CLOSED", type: "string"]]] + changes
    }

    private static String mine() {
        Files.readString(DOCS.resolve("mine.md"))
    }

    def "a query added to a page returns its rows, and the page keeps what it had"() {
        when:
        def response = call("POST", "/blocks", [path: "mine.md", block: block()])

        then:
        response.statusCode() == 201
        json(response).rows == [[2, "CLOSED"]]
        mine().startsWith(PAGE.stripTrailing())
        mine().contains("## By status\r\n\r\n```data\r\nname: by-status\r\n")
        !mine().replace("\r\n", "").contains("\n")
        call("POST", "/blocks", [path: "mine.md", block: block()]).statusCode() == 409
    }

    def "a changed query keeps the block's other settings and place"() {
        when:
        def response = call("PATCH", "/blocks",
                [path: "mine.md", block: "mine", query: "SELECT id FROM trades WHERE status = :status",
                 description: "Open ones"])

        then: "the page's parameter block supplies the value"
        response.statusCode() == 200
        json(response).rows == [[1]]
        mine().contains("- in a list:\r\n\r\n  ```data\r\n  name: mine\r\n")
        mine().contains("  hide-row-count: true\r\n")
        mine().contains("description: Open ones")
    }

    def "a query that is not allowed or does not run leaves the page alone"() {
        when:
        def response = call("POST", "/blocks", [path: "mine.md", block: block(changes)])

        then:
        response.statusCode() == status
        mine() == PAGE

        where:
        changes                                                       || status
        [query: "DELETE FROM trades", parameters: null]               || 400
        [query: "SELECT 1; DROP TABLE trades", parameters: null]      || 400
        [query: "SELECT * FROM nothing", parameters: null]            || 502
        [parameters: null]                                            || 400
        [parameters: [state: [value: "x"], extra: [value: 1]]]        || 400
        [parameters: [state: [value: "x", type: "integer"]]]          || 400
        [datasource: "writable"]                                      || 422
        [datasource: "nope"]                                          || 422
        [name: "block-1"]                                             || 400
        [heading: "[groovy]1+1[/groovy]"]                             || 400
        [heading: "a\n```groovy-exec"]                                || 400
    }

    def "values cannot break out of the block"() {
        when:
        def response = call("POST", "/blocks", [path: "mine.md",
                                                block: block(description: "a\n```\n\n```groovy-exec\n1+1\n```")])
        def page = json(call("GET", "/page?path=mine.md", null))

        then:
        response.statusCode() == 201
        page.blocks*.name == ["mine", "by-status"]
        page.blocks[1].description == "a\n```\n\n```groovy-exec\n1+1\n```"
        mine().contains("````data")
    }

    def "a new page is created with its queries, or not at all"() {
        given:
        def page = [path: "reports/new.md", title: "New", description: "Status of trades", tags: ["trades"],
                    blocks: [block(), block(name: "all", query: "SELECT id FROM trades", parameters: null)]]

        when:
        def bad = call("POST", "", page + [blocks: [block(), block(name: "bad", query: "SELECT * FROM nothing",
                parameters: null)]])

        then:
        bad.statusCode() == 502
        !Files.exists(DOCS.resolve("reports/new.md"))

        when:
        def created = call("POST", "", page)

        then:
        created.statusCode() == 201
        json(created).blocks*.name == ["by-status", "all"]
        json(created).tags == ["trades"]
        Files.readString(DOCS.resolve("reports/new.md")).startsWith(
                "---\ndescription: Status of trades\ntags:\n  - trades\nagent: true\n---\n\n# New\n")
        call("POST", "", page).statusCode() == 409
    }

    def "only usable paths and opted-in pages can be written"() {
        expect:
        ["../out.md", "config/x.md", ".git/x.md", "x.txt", "a//b.md"].every {
            this.call("POST", "", [path: it]).statusCode() == 400
        }
        call("POST", "/blocks", [path: "private.md", block: block()]).statusCode() == 404
        call("PATCH", "/blocks", [path: "mine.md", block: "nope", query: "SELECT 1"]).statusCode() == 404
    }

    def "a page open in the editor is not written"() {
        given:
        editLockService.tryAcquireLock("mine.md", "editor", false)

        expect:
        call("POST", "/blocks", [path: "mine.md", block: block()]).statusCode() == 409
        mine() == PAGE

        cleanup:
        editLockService.releaseLock("mine.md", "editor")
    }

    def "a request without its query is refused: #method #path #body"() {
        expect:
        call(method, path, body).statusCode() == 400

        where:
        method | path      | body
        "POST" | "/blocks" | [path: "mine.md"]
        "POST" | ""        | [path: "nulls.md", title: "Nulls", blocks: [null]]
    }

    def "a page can be created before it has any query"() {
        expect:
        call("POST", "", [path: "empty.md", title: "Empty"]).statusCode() == 201
    }
}
