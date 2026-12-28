package uk.anbu.devnotes.mdtransform.block

import uk.anbu.devnotes.util.DocsPaths;
import org.jsoup.Jsoup
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class ExcalidrawBlockTranslatorSpec extends Specification {

    static final String SCENE = '{"type": "excalidraw",\n "elements": [{"type": "text", "text": "<b> \\"q\\" &"}]}'

    @TempDir
    Path tempDir

    Path docs
    ExcalidrawBlockTranslator translator

    def setup() {
        docs = Files.createDirectories(tempDir.resolve("docs/diagrams")).parent
        translator = new ExcalidrawBlockTranslator({ DocsPaths.resolve(docs, it) })
    }

    private def element(String content) {
        Jsoup.parseBodyFragment(translator.render(content)).body().child(0)
    }

    def "keeps an inline scene intact"() {
        when:
        def block = element(SCENE + "\n")

        then:
        block.hasClass("excalidraw-block")
        block.attr("data-scene") == SCENE
        !block.hasAttr("data-file")
    }

    def "reads the file named by the block: #name"() {
        given:
        Files.writeString(docs.resolve("diagrams/flow.excalidraw"), SCENE)

        when:
        def block = element(name)

        then:
        block.attr("data-scene") == SCENE
        block.attr("data-file") == name

        where:
        name << ["diagrams/flow.excalidraw", "/diagrams/flow.excalidraw"]
    }

    def "explains what is wrong with #problem"() {
        given:
        Files.writeString(tempDir.resolve("secret.excalidraw"), SCENE)
        Files.writeString(docs.resolve("bad.excalidraw"), "not json")

        when:
        def block = element(content)

        then:
        block.hasClass("excalidraw-error")
        block.text().contains(message)

        where:
        problem               | content                      | message
        "a missing file"      | "none.excalidraw"            | "Drawing not found"
        "another extension"   | "notes.md"                   | "Expected the path"
        "several lines"       | "a.excalidraw\nb.excalidraw" | "Expected the path"
        "a path outside docs" | "../secret.excalidraw"       | "outside the docs folder"
        "broken inline JSON"  | "{ oops"                     | "Invalid JSON"
        "JSON without items"  | '{"a": 1}'                   | "Not an Excalidraw scene"
        "a broken file"       | "bad.excalidraw"             | "Invalid JSON"
    }
}
