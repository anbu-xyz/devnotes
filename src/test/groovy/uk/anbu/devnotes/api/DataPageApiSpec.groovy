package uk.anbu.devnotes.api

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.Shared
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/** The data page API, over HTTP against the whole application and an H2 database. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class DataPageApiSpec extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-data-api")
    static final String URL = "jdbc:h2:mem:datapageapi;DB_CLOSE_DELAY=-1"

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        Files.createDirectories(DOCS.resolve("config"))
        Files.writeString(DOCS.resolve("config/datasource.yaml"),
                "db:\n  url: \"$URL\"\n  username: sa\n  password: \"\"\n")
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    @Shared
    Connection database

    static final String PAGE = '''---
description: Open and closed trades
tags: [trades, risk]
agent: true
---
# Trades

```parameter
status: OPEN
```

```data
name: by-status
description: Trades with a status
source: db
query: SELECT id, desk, amount AS "$value", secret FROM trades WHERE status = :status AND id >= :from ORDER BY id
columns-to-exclude: [secret]
parameters:
  from: {value: 1, type: integer}
column-formats:
  "$value": {number-format: "0.0"}
```

- nested in a list:

  ```data
  source: db
  query: SELECT id FROM trades WHERE id IN (:ids) ORDER BY id
  ```

```data
name: sneaky
source: db
query: SELECT id FROM FINAL TABLE (UPDATE trades SET desk = 'changed')
```

```data
name: broken
source: db
query: SELECT * FROM no_such_table
```

```data
name: nowhere
source: missing
query: SELECT 1
```
'''

    def setupSpec() {
        database = DriverManager.getConnection(URL, "sa", "")
        def sql = database.createStatement()
        sql.execute("CREATE TABLE trades (id INT, desk VARCHAR(20), status VARCHAR(10), amount VARCHAR(20), secret VARCHAR(20))")
        sql.execute("INSERT INTO trades VALUES (1, 'rates', 'OPEN', 'USD 10', 'hush-1')")
        sql.execute("INSERT INTO trades VALUES (2, 'fx', 'OPEN', 'USD 20.5', 'hush-2')")
        sql.execute("INSERT INTO trades VALUES (3, 'fx', 'CLOSED', 'USD 30', 'hush-3')")
        Files.writeString(DOCS.resolve("trades.md"), PAGE)
        Files.writeString(DOCS.resolve("private.md"), "```data\nsource: db\nquery: SELECT 1\n```\n")
    }

    def cleanupSpec() {
        database?.close()
        DOCS.toFile().deleteDir()
    }

    private HttpResponse<String> call(String path, Object body = null) {
        def request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
        if (body != null) {
            request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(new ObjectMapper().writeValueAsString(body)))
        }
        HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private static Object json(HttpResponse<String> response) {
        new ObjectMapper().readValue(response.body(), Object)
    }

    private HttpResponse<String> results(String block, Map parameters = null, boolean refresh = false,
                                         String path = "trades.md") {
        call("/api/v1/data-pages/results", [path: path, block: block, parameters: parameters, refresh: refresh])
    }

    def "only opted-in pages are listed, and they can be filtered"() {
        expect:
        json(call("/api/v1/data-pages"))*.path == ["trades.md"]
        json(call("/api/v1/data-pages?tag=risk&q=closed"))[0].tags == ["trades", "risk"]
        json(call("/api/v1/data-pages"))[0].blocks == ["by-status", "block-2", "sneaky", "broken", "nowhere"]
        json(call("/api/v1/data-pages?tag=other")) == []
        json(call("/api/v1/data-pages?q=nothing-like-this")) == []
    }

    def "a page describes its queries and where each parameter value comes from"() {
        when:
        def page = json(call("/api/v1/data-pages/page?path=trades.md"))
        def block = page.blocks[0]

        then:
        page.content.contains("# Trades")
        block.name == "by-status"
        block.description == "Trades with a status"
        block.datasource == "db"
        block.parameters*.name == ["status", "from"]
        block.parameters*.source == ["parameter-block", "data-block"]
        block.parameters[1].type == "integer"
        page.blocks[1].parameters[0].required
    }

    def "a page that is not opted in cannot be read or run"() {
        expect:
        call("/api/v1/data-pages/page?path=private.md").statusCode() == 404
        results("block-1", null, false, "private.md").statusCode() == 404
        results("block-1", null, false, "absent.md").statusCode() == 404
        call("/api/v1/data-pages/page?path=../secret.md").statusCode() >= 400
    }

    def "rows come with converted values and the text the page shows, without hidden columns"() {
        when:
        def response = json(results("by-status"))

        then:
        response.parameters == [status: "OPEN", from: 1]
        response.columns*.name == ["ID", "DESK", "\$value"]
        response.columns[2].currency == "USD"
        response.rows == [[1, "rates", 10], [2, "fx", 20.5]]
        response.display == [["1", "rates", "10.0"], ["2", "fx", "20.5"]]
        !response.truncated

        and: "the hidden column is not written to disk either"
        DOCS.toFile().listFiles().findAll { it.name.endsWith(".data.output") }.every { !it.text.contains("hush") }
    }

    def "the caller's values override the page's defaults without changing the page"() {
        expect:
        json(results("by-status", [status: "CLOSED"])).rows*.getAt(0) == [3]
        json(results("by-status", [from: "2"])).rows*.getAt(0) == [2]
        json(results("block-2", [ids: [1, 3]])).rows == [[1], [3]]
        Files.readString(DOCS.resolve("trades.md")) == PAGE
    }

    def "a result without rows still has its columns"() {
        when:
        def response = json(results("by-status", [status: "NONE"]))

        then:
        response.columns*.name == ["ID", "DESK", "\$value"]
        response.columns*.type == ["integer", "string", "decimal"]
        response.rows == []
        response.display == []
    }

    def "cached rows are returned until a refresh, which the page then shows"() {
        given:
        def before = json(results("block-2", [ids: [2]]))
        database.createStatement().execute("UPDATE trades SET id = 22 WHERE id = 2")

        expect:
        json(results("block-2", [ids: [2]])).fetchedAt == before.fetchedAt
        json(results("block-2", [ids: [2]], true)).rows == []

        cleanup:
        database.createStatement().execute("UPDATE trades SET id = 2 WHERE id = 22")
    }

    def "a query that changes data is rolled back"() {
        when:
        def response = results("sneaky")
        def desks = database.createStatement().executeQuery("SELECT COUNT(*) FROM trades WHERE desk = 'changed'")
        desks.next()

        then:
        response.statusCode() == 200
        desks.getInt(1) == 0
    }

    def "a bad request says what is wrong: #block #parameters"() {
        when:
        def response = results(block, parameters)

        then:
        response.statusCode() == status
        json(response).error.contains(message)

        where:
        block       | parameters          || status | message
        "absent"    | null                || 404    | "No data block named absent"
        "by-status" | [other: 1]          || 400    | "Unknown parameter: other"
        "by-status" | [from: "one"]       || 400    | "Not a valid integer"
        "by-status" | [from: [x: 1]]      || 400    | "needs a value"
        "by-status" | [from: []]          || 400    | "needs a value"
        "block-2"   | null                || 400    | "No value for: ids"
        "broken"    | null                || 502    | "Query failed"
        "nowhere"   | null                || 422    | "Datasource not configured"
    }

    def "the OpenAPI document covers the data pages"() {
        expect:
        json(call("/v3/api-docs")).paths.keySet().containsAll(
                ["/api/v1/data-pages", "/api/v1/data-pages/page", "/api/v1/data-pages/results"])
    }

    def "a page is read as Markdown with queries run when #refresh is asked for"() {
        when:
        def response = call("/api/v1/data-pages/markdown", [path: "trades.md", refresh: refresh])

        then:
        response.statusCode() == status

        where:
        refresh   | status
        null      | 200
        "missing" | 200
        "all"     | 200
        "never"   | 400
    }
}
