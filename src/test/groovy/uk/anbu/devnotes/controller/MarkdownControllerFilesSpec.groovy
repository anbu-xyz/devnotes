package uk.anbu.devnotes.controller

import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.module.MarkdownRenderer
import uk.anbu.devnotes.module.SlidesRenderer
import uk.anbu.devnotes.service.ConfigService

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The file viewer's less common paths. */
class MarkdownControllerFilesSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    def controller = new MarkdownController(Stub(MarkdownRenderer), TestTemplates.ENGINE, config, Stub(SlidesRenderer), Stub(uk.anbu.devnotes.service.RecentViews, constructorArgs: [Stub(ConfigService)]))

    private Path write(String name, String content = "x") {
        def file = docs.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    def "clearing the cache removes only that page's saved results"() {
        given:
        ["n/page.md", "n/page.1.output", "n/page.2.rest.output", "n/other.1.output", "n/page.txt"].each { write(it) }

        expect:
        controller.clearMarkdownCache("n/page.md").body == "2"
        Files.exists(docs.resolve("n/other.1.output"))
        controller.clearMarkdownCache("n/gone.md").statusCode.value() == 404
        controller.clearMarkdownCache("../x.md").statusCode.value() == 500
    }

    def "each kind of file has a viewer: #name"() {
        given:
        write(name, content)

        expect:
        controller.markdown("/" + name, [:], false).statusCode.value() == 200

        where:
        name              | content
        "d/_part.md"      | "# part"
        "d/deep.md"       | "---\ntitle: T\ntype: slides\n---\n# one"
        "a.excalidraw"    | '{"type":"excalidraw","elements":[]}'
        "a.mmd"           | "graph TD; A-->B"
        "a.puml"          | "@startuml\n@enduml"
        "a.MJS"           | "let a"
        "a.sql"           | "select 1"
        "a.yaml"          | "a: 1"
    }

    def "a drawing is shown as such and a folder is listed"() {
        given:
        write("d/a.excalidraw", '{"type":"excalidraw","elements":[]}')

        expect:
        controller.markdown("d/a.excalidraw", [:], false).body.contains("excalidraw")
        controller.markdown("/", [:], false).headers.getFirst("Location") == "/renderDirectoryContents?directoryName=."
        controller.markdown("d", null, false).statusCode.value() == 302
    }

    def "saving over a newer file keeps both, under a free conflict name"() {
        given:
        write("s.md")
        write("s.md_conflict")
        def old = LocalDateTime.now().minusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))

        when:
        def response = controller.saveMarkdown("s.md", old, "mine")

        then:
        response.statusCode.value() == 409
        response.body.newFilename == "s.md_conflict_1"
        Files.readString(docs.resolve("s.md_conflict_1")) == "mine"
    }
}
