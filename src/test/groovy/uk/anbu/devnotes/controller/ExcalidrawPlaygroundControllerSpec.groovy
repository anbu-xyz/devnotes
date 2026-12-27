package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.jsoup.Jsoup
import org.springframework.http.HttpStatus
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.util.DocsPaths

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class ExcalidrawPlaygroundControllerSpec extends Specification {

    static final String SCENE = '{"elements": []}'

    @TempDir
    Path tempDir

    Path docs
    ExcalidrawPlaygroundController controller

    def setup() {
        docs = Files.createDirectory(tempDir.resolve("docs"))
        def engine = TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")),
                Paths.get("target/jte-test-classes"), ContentType.Html)
        controller = new ExcalidrawPlaygroundController(engine, Stub(ConfigService) { getDocsDirectory() >> docs.toString() })
    }

    private def source(String file) {
        Jsoup.parse(controller.playground(file).body).getElementById("initialContent")
    }

    def "starts empty, then restores the autosaved drawing"() {
        expect:
        source(null).wholeText() == ""

        when:
        controller.autosave(SCENE)

        then:
        source(null).wholeText() == SCENE
        source(null).attr("data-from-file") == "false"
    }

    def "saves a drawing and opens it by name"() {
        when:
        def response = controller.save("diagrams/a.excalidraw", SCENE)

        then:
        response.statusCode == HttpStatus.OK
        source("diagrams/a.excalidraw").wholeText() == SCENE
        source("diagrams/a.excalidraw").attr("data-save-path") == "diagrams/a.excalidraw"
    }

    def "reports a missing drawing without offering to save over it"() {
        when:
        def element = source(file)

        then:
        element.attr("data-load-error").contains("not found")
        element.attr("data-save-path") == ""
        element.attr("data-from-file") == "true"

        where:
        file << ["none.excalidraw", "config.yaml"]
    }

    def "reports a drawing that cannot be read"() {
        given:
        Files.write(docs.resolve("binary.excalidraw"), [0xff, 0xfe, 0xfd] as byte[])

        expect:
        source("binary.excalidraw").attr("data-load-error").contains("Could not read")
    }

    def "only saves drawings"() {
        expect:
        controller.save("config/datasource.yaml", SCENE).statusCode == HttpStatus.BAD_REQUEST
        !Files.exists(docs.resolve("config/datasource.yaml"))
    }

    def "refuses to #action outside the docs folder"() {
        given:
        Files.writeString(tempDir.resolve("secret.excalidraw"), "secret")

        when:
        request(controller)

        then:
        thrown(DocsPaths.OutsideDocsException)
        Files.readString(tempDir.resolve("secret.excalidraw")) == "secret"

        where:
        action | request
        "open" | { it.playground("../secret.excalidraw") }
        "save" | { it.save("../secret.excalidraw", SCENE) }
    }

    def "reports a failed save"() {
        given:
        Files.createDirectories(docs.resolve("taken.excalidraw"))

        expect:
        controller.save("taken.excalidraw", SCENE).statusCode == HttpStatus.INTERNAL_SERVER_ERROR
    }
}
