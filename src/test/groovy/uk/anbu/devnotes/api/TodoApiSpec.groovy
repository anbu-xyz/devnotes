package uk.anbu.devnotes.api

import com.fasterxml.jackson.databind.ObjectMapper

import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path

/** The todo API and its OpenAPI document, over HTTP against the whole application. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class TodoApiSpec extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-todo-api")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    private HttpResponse<String> call(String method, String path, Object body = null, Map headers = [:]) {
        def request = HttpRequest.newBuilder(URI.create("http://localhost:$port$path"))
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body instanceof String ? body : new ObjectMapper().writeValueAsString(body)))
        if (body != null) {
            request.header("Content-Type", "application/json")
        }
        headers.each { name, value -> request.header(name, value) }
        HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private static Object json(HttpResponse<String> response) {
        new ObjectMapper().readValue(response.body(), Object)
    }

    def "an item can be added, read, changed and deleted"() {
        when:
        def created = call("POST", "/api/v1/todos", [summary: "Try the API"])
        def id = json(created).id

        then:
        created.statusCode() == 201
        created.headers().firstValue("Location").get() == "/api/v1/todos/$id"
        json(call("GET", "/api/v1/todos?status=not-started"))*.summary == ["Try the API"]

        when:
        def changed = call("PATCH", "/api/v1/todos/$id", [status: "completed"])

        then:
        changed.statusCode() == 200
        json(call("GET", "/api/v1/todos/$id")).status == "completed"

        expect:
        call("DELETE", "/api/v1/todos/$id").statusCode() == 204
        json(call("GET", "/api/v1/todos")) == []
    }

    def "the running application says where it is"() {
        when:
        def server = new ObjectMapper().readValue(new File("target/discovery/${port}.json"), Map)

        then:
        server.url == "http://localhost:$port"
        server.docsDirectory == DOCS.toString()
    }

    def "the guide for agents is served as written in the repository"() {
        when:
        def response = call("GET", "/api/v1/skill")

        then:
        response.statusCode() == 200
        response.headers().firstValue("Content-Type").get().startsWith("text/markdown")
        response.body() == Files.readString(Path.of(".agents/skills/data-pages/SKILL.md"))
    }

    def "errors say what was wrong"() {
        when:
        def missing = call("GET", "/api/v1/todos/nope")
        def invalid = call("POST", "/api/v1/todos", [summary: "x", due: "friday"])

        then:
        missing.statusCode() == 404
        json(missing).error == "No todo item with id nope"
        invalid.statusCode() == 400
        json(invalid).error.startsWith("due must be")
        call("POST", "/api/v1/todos", "{not json").statusCode() == 400
    }

    def "another website cannot use the API"() {
        expect:
        call("POST", "/api/v1/todos", [summary: "x"], [Origin: "https://example.com"]).statusCode() == 403
    }

    def "the OpenAPI document describes the todo, data page and database APIs and nothing else"() {
        when:
        def document = json(call("GET", "/v3/api-docs"))

        then:
        document.info.title == "devnotes"
        document.paths.keySet().findAll { !it.startsWith("/api/v1/database/") } == ["/api/v1/todos", "/api/v1/todos/{id}", "/api/v1/data-pages",
                                    "/api/v1/data-pages/page", "/api/v1/data-pages/results", "/api/v1/data-pages/markdown", "/api/v1/skill", "/api/v1/data-pages/blocks"] as Set
        document.paths.keySet().findAll { it.startsWith("/api/v1/database/") } ==
                ["datasources", "datasources/{datasource}/schemas", "schema-pages", "schema-pages/{name}",
                 "schema-pages/{name}/sources", "schema-pages/{name}/diff", "schema-pages/{name}/sync",
                 "schema-pages/{name}/tables/{table}"].collect { "/api/v1/database/" + it } as Set
        document.paths["/api/v1/todos"].keySet() == ["get", "post"] as Set
        document.paths["/api/v1/todos/{id}"].keySet() == ["get", "patch", "delete"] as Set
        document.paths["/api/v1/todos"].post.requestBody.content["application/json"].schema["\$ref"].endsWith("/NewTodo")
        document.components.schemas.NewTodo.required == ["summary"]
        document.components.schemas.Todo.get('properties').keySet() ==
                ["id", "summary", "status", "created", "due", "description", "completed"] as Set
        document.paths["/api/v1/todos"].post.responses.keySet() == ["201", "400", "409"] as Set
    }
}
