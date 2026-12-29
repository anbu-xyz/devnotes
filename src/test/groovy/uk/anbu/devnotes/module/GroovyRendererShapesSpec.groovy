package uk.anbu.devnotes.module

import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HtmlBlock
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class GroovyRendererShapesSpec extends Specification {

    @TempDir
    Path temp

    def renderer = new GroovyRenderer({ Optional.of("driver") }, new uk.anbu.devnotes.scripting.ScriptEnvironment(null))

    private static FencedCodeBlock block(String literal) {
        def block = new FencedCodeBlock()
        block.literal = literal
        block
    }

    private String html(String literal, String cache) {
        (renderer.renderResultWrapped(block(literal), temp.resolve(cache).toString(), "id").get() as HtmlBlock).literal
    }

    def "header settings are optional, and a saved result is used again"() {
        given:
        def previous = System.getProperty("webdriver.chrome.driver")

        expect:
        html("cache-enabled: true\n---\n'<b>x</b>'", "a").contains("<b>x</b>")
        html("output: nonsense\n---\n'x'", "b").contains("Unknown target type")
        html("output: [x\n---\n'y'", "c").contains("y")
        html("\n---\n'z'", "d").contains("z")
        html("output: code-block\n---\nnull as String", "e") != null

        and: "from the cache"
        html("output: text\n---\n'<a>'", "f") == html("output: text\n---\n'<a>'", "f")

        and: "failures are shown, saved or not"
        html("throw new RuntimeException('boom')", "g").contains("boom")
        html("cache-enabled: false\n---\nthrow new RuntimeException('boom')", "h").contains("boom")
        html("cache-enabled: false\n---\n'ok'", "i").contains("ok")

        cleanup:
        previous == null ? System.clearProperty("webdriver.chrome.driver")
                : System.setProperty("webdriver.chrome.driver", previous)
    }

    def "a cache that cannot be removed does not stop a refresh"() {
        given: "a folder, not empty, where the cache file belongs"
        Files.createDirectories(temp.resolve("full/inside"))

        when:
        renderer.renderResultFresh(block("cache-enabled: false\n---\n'ok'"), temp.resolve("full").toString(), "id")

        then:
        noExceptionThrown()
    }
}
