package uk.anbu.devnotes.module

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import com.fasterxml.jackson.databind.ObjectMapper
import org.jsoup.Jsoup
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.code.DatabaseMetadataBlockTranslator
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.types.Markdown
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Files
import java.nio.file.Path

import static com.github.tomakehurst.wiremock.client.WireMock.*

/**
 * Compares the HTML of sample pages in {@code render-snapshots} with what was recorded, so that a change
 * to the rendering pipeline shows every difference it makes. After an intended change, record again with
 * {@code -Dsnapshots.update=true} and review the diff.
 */
class RenderSnapshotSpec extends Specification {

    static final Path SNAPSHOTS = Path.of("src/test/resources/render-snapshots")

    @TempDir
    Path docs

    def "#page renders as recorded"() {
        given:
        def rest = new WireMockServer(WireMockConfiguration.options().dynamicPort())
        rest.start()
        rest.stubFor(get(urlEqualTo("/people")).willReturn(okJson('[{"name":"Ann","age":41},{"name":"Bo","age":7}]')))

        def config = Stub(ConfigService) {
            getDocsDirectory() >> { docs.toString() }
            getSqlMaxRows() >> 100
            getDataSourceConfig("sample") >> new ConfigService.DataSourceConfig(
                    "sample", "jdbc:h2:mem:snapshots;INIT=CREATE TABLE IF NOT EXISTS pet(name VARCHAR, age INT)\\;" +
                    "MERGE INTO pet KEY(name) VALUES ('Rex', 3), ('Tom <b>', NULL)", "sa", "", false)
        }
        def renderer = new MarkdownRenderer(new GroovyRenderer({ Optional.empty() }, new uk.anbu.devnotes.scripting.ScriptEnvironment(null)),
                { config.getDataSourceConfig(it) }, config, new DatabaseMetadataBlockTranslator(), null)

        ["images", "notes"].each { Files.createDirectories(docs.resolve(it)) }
        Files.writeString(docs.resolve("Home.md"), "# Home")
        Files.writeString(docs.resolve("box.excalidraw"), '{"type":"excalidraw","elements":[]}')
        def markdownFile = new MarkdownFile(docs, "notes/sample.md")
        def source = Files.readString(SNAPSHOTS.resolve("${page}.md")).replace("REST_URL", rest.baseUrl())

        when:
        def html = renderer.convertMarkdown(new Markdown(source), markdownFile, [:]).html()
        def actual = normalise(html, rest.baseUrl())
        def expectedFile = SNAPSHOTS.resolve("${page}.html")
        if (Boolean.getBoolean("snapshots.update")) {
            Files.writeString(expectedFile, actual)
        }

        then:
        actual == Files.readString(expectedFile).replace("\r\n", "\n")

        cleanup:
        rest.stop()

        where:
        page << ["blocks", "inline", "containers"]
    }

    // the same document whatever the white space between tags and the order of attributes; ids and ports differ
    private static String normalise(String html, String restUrl) {
        def body = Jsoup.parseBodyFragment(html.replace("\r\n", "\n")).body()
        body.ownerDocument().outputSettings().indentAmount(2)
        // some attributes and JSON values come from unordered maps
        body.select("[data-item]").each { element ->
            def json = new ObjectMapper()
            def item = json.readValue(element.attr("data-item"), Map)
            element.attr("data-item", json.writeValueAsString(new TreeMap(item)))
        }
        body.select("*").each { element ->
            def attributes = element.attributes().asList().collect { [it.key, it.value] }.sort { it[0] }
            attributes.each { element.removeAttr(it[0]) }
            attributes.each { element.attr(it[0], it[1]) }
        }
        body.html()
                .replace(restUrl, "REST_URL")
                .replaceAll(/[0-9a-f]{16,}/, "HASH")
                .replaceAll(/\n\s*\n/, "\n") + "\n"
    }
}
