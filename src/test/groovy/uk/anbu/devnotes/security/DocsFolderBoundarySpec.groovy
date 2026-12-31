package uk.anbu.devnotes.security

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.web.servlet.MockMvc
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication
import uk.anbu.devnotes.util.FileBasedCache

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*

/** Every endpoint that turns a request value into a file path must stay inside the docs folder. */
@SpringBootTest(classes = DevnotesApplication)
@AutoConfigureMockMvc
class DocsFolderBoundarySpec extends Specification {

    static final Path BASE = Files.createTempDirectory("devnotes-boundary")
    static final Path DOCS = BASE.resolve("docs")
    static final Path OUTSIDE = BASE.resolve("outside")
    static final String DB = "jdbc:h2:mem:boundary;DB_CLOSE_DELAY=-1"
    static final String SECRET = "TOP-SECRET"
    static final String SCRIPT = "new File('${BASE.toString().replace('\\', '/')}/outside/ran.txt').text = 'x'"

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        Files.createDirectories(DOCS.resolve("config"))
        Files.writeString(DOCS.resolve("config/datasource.yaml"),
                "db:\n  url: \"$DB\"\n  username: sa\n  password: \"\"\n")
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @Autowired
    MockMvc mvc

    ListAppender<ILoggingEvent> refusals = new ListAppender<>()

    def setupSpec() {
        DriverManager.getConnection(DB, "sa", "").withCloseable {
            it.createStatement().execute("CREATE TABLE IF NOT EXISTS boundary_t (id INT)")
        }
    }

    def cleanupSpec() {
        BASE.toFile().deleteDir()
    }

    def setup() {
        OUTSIDE.toFile().deleteDir()
        Files.createDirectories(OUTSIDE)
        Files.createDirectories(DOCS.resolve("sub"))
        outside("secret.md", "# $SECRET\n\n```groovy-exec\nprintln 1\n```\n")
        outside("secret.txt", SECRET)
        outside("secret.abc.output", "x")
        outside("secret.png", SECRET)
        outside("secret.puml", "@startuml\nA->B: $SECRET\n@enduml\n")
        outside("run.groovy", SCRIPT)
        outside("card.yaml", "question: $SECRET\nanswer: a\n")
        refusals.start()
        ((Logger) LoggerFactory.getLogger("uk.anbu.devnotes.util.DocsPaths")).addAppender(refusals)
    }

    def cleanup() {
        ((Logger) LoggerFactory.getLogger("uk.anbu.devnotes.util.DocsPaths")).detachAppender(refusals)
    }

    /**
     * A leading slash means "from the docs folder", so where full paths start with one (Linux, macOS)
     * these requests stay inside and there is nothing to refuse.
     */
    private static List<String> staysInsideWhenFullPathStartsWithSlash() {
        OUTSIDE.toString().startsWith("/")
                ? ["deleting by full path", "listing a folder", "reading by full path", "a plantuml file"]
                : []
    }

    private static void outside(String name, String content) {
        Files.writeString(OUTSIDE.resolve(name), content)
    }

    private static Map<String, String> snapshot() {
        Files.walk(OUTSIDE).withCloseable { stream ->
            stream.toList().collectEntries {
                [OUTSIDE.relativize(it).toString(), Files.isDirectory(it) ? "<dir>" : Files.readString(it)]
            }
        }
    }

    private static String abs(String name) {
        OUTSIDE.resolve(name).toString().replace('\\', '/')
    }

    private def form(String url, Map params) {
        def request = post(url)
        params.each { k, v -> request.param(k, v as String) }
        request
    }

    private def query(String url, Map params) {
        def request = get(url)
        params.each { k, v -> request.param(k, v as String) }
        request
    }

    private def json(String url, Map body) {
        post(url).contentType(MediaType.APPLICATION_JSON).content(new ObjectMapper().writeValueAsString(body))
    }

    /** Sends the request; an exception escaping the app counts as a refusal of the request. */
    private def send(def request) {
        try {
            def response = mvc.perform(request).andReturn().response
            [status: response.status, body: response.contentAsString + (response.getHeader("Location") ?: "")]
        } catch (Exception e) {
            [status: 500, body: ""]
        }
    }

    def "refuses #name"() {
        given:
        def before = snapshot()

        when:
        def result = send(request.call())

        then:
        snapshot() == before
        !result.body.contains(SECRET)
        !refusals.list.empty || name in staysInsideWhenFullPathStartsWithSlash()

        where:
        name                     | request
        "creating a folder"      | { form("/createSubdirectory", [path: "..", name: "outside/new"]) }
        "creating a file"        | { form("/createMarkdown", [path: "../outside", name: "new.md"]) }
        "renaming out"           | { Files.writeString(DOCS.resolve("sub/a.md"), "a"); form("/renameEntry", [path: "sub", oldName: "a.md", newName: "../../outside/a.md"]) }
        "renaming in"            | { form("/renameEntry", [path: "../outside", oldName: "secret.txt", newName: "../docs/stolen.txt"]) }
        "copying in"             | { form("/copyFileEntry", [path: "", oldName: "../outside/secret.txt", newName: "stolen2.txt"]) }
        "deleting a file"        | { form("/deleteEntry", [path: "../outside", name: "secret.txt"]) }
        "deleting by full path"  | { form("/deleteEntry", [path: "", name: abs("secret.txt")]) }
        "listing a folder"       | { query("/renderDirectoryContents", [directoryName: OUTSIDE.toString()]) }
        "uploading to a folder"  | { multipart("/uploadFile").file(new MockMultipartFile("file", "up.txt", "text/plain", "x".bytes)).param("path", "../outside") }
        "uploading a file name"  | { multipart("/uploadFile").file(new MockMultipartFile("file", "../outside/up.txt", "text/plain", "x".bytes)).param("path", "") }
        "viewing markdown"       | { query("/markdownViewer", [filename: "../outside/secret.md"]) }
        "editing markdown"       | { query("/markdownEditor", [filename: "../outside/secret.md"]) }
        "reading a text file"    | { query("/markdown", [filename: "../outside/secret.txt"]) }
        "reading by full path"   | { query("/markdown", [filename: abs("secret.txt")]) }
        "clearing a cache"       | { form("/markdown/clear-cache", [filename: "../outside/secret.md"]) }
        "creating markdown"      | { form("/createNewMarkdown", [filename: "../outside/new.md"]) }
        "saving markdown"        | { post("/saveMarkdown").param("filename", "../outside/secret.md").param("timestampOfFileInEditor", "2099-01-01 00:00:00").contentType(MediaType.TEXT_PLAIN).content("changed") }
        "an image"               | { query("/image", [filename: "../outside/secret.png"]) }
        "a plantuml file"        | { query("/plantuml", [filename: abs("secret.puml")]) }
        "a data block fragment"  | { json("/datablock/fragment", [markdownFile: "../outside/secret.md", datablockId: "x"]) }
        "a data block edit"      | { json("/datablock/edit", [markdownFile: "../outside/secret.md", blockId: "x", newContent: "y"]) }
        "a data block export"    | { json("/datablock/export-excel", [markdownFile: "../outside/secret.md", datablockId: "x"]) }
        "a groovy block fragment" | { json("/groovy/fragment", [markdownFile: "../outside/secret.md", groovyId: "x"]) }
        "a groovy block edit"    | { json("/groovy/edit", [markdownFile: "../outside/secret.md", blockId: FileBasedCache.generateHash("println 1\n"), newContent: "println 2"]) }
        "a rest block"           | { json("/restblock/fragment", [markdownFile: "../outside/secret.md", restblockId: "x"]) }
        "a todo status"          | { json("/todo/advance-status", [markdownFile: "../outside/secret.md", todoId: "x", itemIndex: 0]) }
        "a new todo item"        | { json("/todo/add-item", [markdownFile: "../outside/secret.md", todoId: "x", summary: "s"]) }
        "a todo edit"            | { json("/todo/edit-item", [markdownFile: "../outside/secret.md", todoId: "x", summary: "s", itemIndex: 0]) }
        "todo filters"           | { json("/todo/save-filters", [markdownFile: "../outside/secret.md", todoId: "x"]) }
        "a flashcard review"     | { form("/flashcards/review", [relativePath: "../../../outside/card.yaml", quality: 5]) }
        "a new flashcard"        | { form("/flashcards/new", [topic: "../../../outside", question: "q", answer: "a"]) }
        "a flashcard edit"       | { form("/flashcards/edit/" + "../../../outside/card.yaml".bytes.encodeBase64Url().toString(), [question: "q", answer: "a"]) }
        "table metadata"         | { form("/database/fetch-metadata", [configName: "db", targetName: "../../outside/meta", tablePattern: "BOUNDARY_T"]) }
        "a search folder"        | { query("/search", [q: "SECRET", path: "../outside", json: true]) }
    }

    def "cannot run a script outside the docs folder: #name"() {
        when:
        send(request.call())

        then:
        !Files.exists(OUTSIDE.resolve("ran.txt"))

        where:
        name             | request
        "run file"       | { form("/groovy/execute-file", [path: "../outside", name: "run.groovy"]) }
        "full path"      | { form("/groovy/execute-file", [path: "", name: abs("run.groovy")]) }
    }

    def "cannot schedule a script outside the docs folder by full path"() {
        given:
        def added = send(form("/scheduler/add", [cronExpression: "0 0 0 1 1 ? 2099", scriptFile: abs("run.groovy")]))
        def id = (added.body =~ /[0-9a-f]{8}-[0-9a-f-]{27}/)[0]

        when:
        send(post("/scheduler/execute/$id"))

        then:
        !Files.exists(OUTSIDE.resolve("ran.txt"))

        cleanup:
        send(delete("/scheduler/delete/$id"))
    }

    def "the docs folder itself cannot be deleted"() {
        when:
        send(form("/deleteEntry", [path: "", name: "."]))

        then:
        Files.exists(DOCS.resolve("config/datasource.yaml"))
    }
}
