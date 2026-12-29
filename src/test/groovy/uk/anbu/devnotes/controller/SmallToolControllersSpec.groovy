package uk.anbu.devnotes.controller

import com.fasterxml.jackson.databind.ObjectMapper
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.module.PlantumlRenderer
import uk.anbu.devnotes.service.ConfigService

import java.nio.file.Files
import java.nio.file.Path

class SmallToolControllersSpec extends Specification {

    static final String DIAGRAM = "@startuml\nA -> B\n@enduml\n"

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }

    def "base64 text is decoded into a file in the temp folder"() {
        given:
        def controller = new Base64Controller(TestTemplates.ENGINE)
        def name = "devnotes-base64-${System.nanoTime()}.txt".toString()
        def request = new Base64Controller.EncodeToFileRequest(encodedText: "aGVsbG8=", decodeToFile: name)
        def file = Path.of(System.getProperty("java.io.tmpdir"), name)

        expect:
        controller.base64().statusCode.value() == 200
        controller.base64(request).body.startsWith("written to file: ")
        controller.base64(request).statusCode.value() == 200
        Files.readString(file) == "hello"

        cleanup:
        Files.deleteIfExists(file)
    }

    def "a file that cannot be written is reported"() {
        given:
        def request = new Base64Controller.EncodeToFileRequest(encodedText: "aGVsbG8=",
                decodeToFile: "no-such-folder-${System.nanoTime()}/x.txt")

        expect:
        new Base64Controller(TestTemplates.ENGINE).base64(request).statusCode.value() == 500
    }

    def "PlantUML is drawn from a file or from the request"() {
        given:
        Files.writeString(docs.resolve("seq.puml"), DIAGRAM)
        def controller = new PlantumlController(new PlantumlRenderer(config))

        expect:
        controller.renderPlantuml("seq.puml").body.contentAsByteArray.length > 100
        controller.renderPlantuml("missing.puml").statusCode.value() == 404
        controller.renderPlantumlContent(DIAGRAM).body.contentAsByteArray.length > 100
    }

    def "a renderer that fails is reported"() {
        given:
        def renderer = Stub(PlantumlRenderer, constructorArgs: [config]) {
            renderPlantuml(_ as String, _ as String) >> { throw new IllegalStateException("boom") }
            renderPlantuml(_ as String) >> { throw new IOException("boom") }
        }
        def controller = new PlantumlController(renderer)

        expect:
        controller.renderPlantuml("x.puml").statusCode.value() == 500
        controller.renderPlantumlContent(DIAGRAM).statusCode.value() == 500
    }

    def "a Groovy script's result is returned as text or HTML"() {
        given:
        def controller = new GroovyController(new uk.anbu.devnotes.scripting.ScriptEnvironment(config))

        expect:
        controller.groovyToText("'a' + 'b'").body == "ab"
        controller.groovyToHtml("'<b>x</b>'").headers.contentType.toString() == "text/html"
        controller.groovyToText("throw new RuntimeException('no')").statusCode.value() == 500
    }

    def "searching file names opens the only match, lists several and reports none"() {
        given:
        def controller = new SearchLocationController(config, TestTemplates.ENGINE, new ObjectMapper())
        Files.createDirectories(docs.resolve("sub dir"))
        ["sub dir/trade one.md", "plan-a.md", "plan-b.md"].each { Files.writeString(docs.resolve(it), "x") }

        expect:
        controller.searchLocation("trade", null, false).headers.getFirst("Location") ==
                "/markdown?filename=sub+dir/trade+one.md"
        controller.searchLocation("plan", "sub", false).body.contains("plan-b.md")
        controller.searchLocation("plan", null, true).body.contains("plan-a.md")
        controller.searchLocation("nothing", null, true).statusCode.value() == 404
        controller.searchLocation("nothing", null, false).statusCode.value() == 200
    }

    def "a search of a missing folder is reported"() {
        given:
        def controller = new SearchLocationController(
                Stub(ConfigService) { getDocsDirectory() >> { docs.resolve("gone").toString() } },
                TestTemplates.ENGINE, new ObjectMapper())

        expect:
        controller.searchLocation("x", null, false).statusCode.value() == 500
    }
}
