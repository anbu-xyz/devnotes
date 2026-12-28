package uk.anbu.devnotes.service

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import org.springframework.web.server.ResponseStatusException
import spock.lang.AutoCleanup
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.types.MarkdownFile
import uk.anbu.devnotes.util.FileBasedCache

import java.nio.file.Files
import java.nio.file.Path

import static com.github.tomakehurst.wiremock.client.WireMock.*
import static uk.anbu.devnotes.service.PageMarkdownService.Refresh.*

class PageMarkdownServiceSpec extends Specification {

    @TempDir
    Path docs

    @AutoCleanup("stop")
    WireMockServer server = new WireMockServer(WireMockConfiguration.options().dynamicPort())

    boolean readOnly = true
    ConfigService config = Stub(ConfigService) {
        getDocsDirectory() >> { docs.toString() }
        getSqlMaxRows() >> 500
        getDataSourceConfig("pets") >> {
            new ConfigService.DataSourceConfig("pets",
                    "jdbc:h2:mem:markdown;INIT=CREATE TABLE IF NOT EXISTS pet(name VARCHAR)\\;" +
                            "MERGE INTO pet KEY(name) VALUES ('Rex'), ('a|b')", "sa", "", readOnly)
        }
    }
    PageMarkdownService service

    def setup() {
        server.start()
        server.stubFor(get(urlEqualTo("/people")).willReturn(okJson('[{"name":"Ann"}]')))
        service = new PageMarkdownService(new DataPageService(config, Stub(ExchangeRateService)), config)
    }

    private String render(String body, PageMarkdownService.Refresh refresh = NONE) {
        Files.writeString(docs.resolve("p.md"), "---\nagent: true\n---\n" + body)
        service.markdown("p.md", refresh)
    }

    private static String fence(String info, String source) {
        "```${info}\n${source}\n```\n"
    }

    def "a page that has not opted in is not found"() {
        given:
        Files.writeString(docs.resolve("closed.md"), "# Closed")

        when:
        service.markdown("closed.md", NONE)

        then:
        thrown(ResponseStatusException)
    }

    def "a query runs only when asked, and its saved rows are shown afterwards"() {
        given:
        def page = "# Pets\n\n" + fence("data", "name: all-pets\nsource: pets\nquery: SELECT name FROM pet ORDER BY name")

        expect:
        render(page).contains("not yet run")

        and:
        with(render(page, MISSING)) {
            it.contains("**Data: all-pets**, datasource pets")
            it.contains("| NAME |\n| --- |\n| Rex |\n| a\\|b |")
            !it.contains("```data")
        }

        and:
        render(page).contains("| Rex |")
    }

    def "a query on a datasource that may write is not run"() {
        given:
        readOnly = false

        when:
        def markdown = render(fence("data", "source: pets\nquery: SELECT name FROM pet"), ALL)

        then:
        markdown.contains("Not run: the datasource is not read only.")
        markdown.contains("not yet run")
    }

    def "a GET request runs when asked and its headers are never shown"() {
        given:
        def page = fence("rest", "url: ${server.baseUrl()}/people\nheaders:\n  Authorization: Bearer secret")

        expect:
        render(page).contains("not yet run")

        and:
        with(render(page, MISSING)) {
            it.contains("**REST: GET ${server.baseUrl()}/people**")
            it.contains("| name |\n| --- |\n| Ann |")
            !it.contains("secret")
        }
    }

    def "a request other than GET is never sent"() {
        when:
        def markdown = render(fence("rest", "url: ${server.baseUrl()}/people\nmethod: POST\nbody: secret"), ALL)

        then:
        markdown.contains("only GET requests are run")
        !markdown.contains("secret")
        server.allServeEvents.isEmpty()
    }

    def "a script is never run, and its saved HTML becomes Markdown"() {
        given:
        def script = 'throw new IllegalStateException("ran")\n'
        def page = fence("groovy-exec", script.stripTrailing())

        expect:
        render(page, ALL).contains("not yet run")

        when:
        def cache = FileBasedCache.generateCacheFileName(new MarkdownFile(docs, "p.md"), script)
        Files.writeString(Path.of(cache), "<h2>Totals</h2><table><tr><th>a</th></tr><tr><td><b>1</b></td></tr></table>")

        then:
        render(page).contains("## Totals\n\n| a |\n| --- |\n| **1** |")
    }

    def "tags become ordinary Markdown, but not in code or typed HTML"() {
        given:
        Files.writeString(docs.resolve("Other Page.md"), "x")

        when:
        def markdown = render("[red]late[/red] [-v-] [[Other Page|there]] `[-v-]`\n\n<div>[-x-]</div>\n\n" +
                "| a |\n|---|\n| [[Nowhere\\|n]] |\n")

        then:
        markdown.contains("**late** ✓ [there](<Other Page.md>) `[-v-]`")
        markdown.contains("<div>[-x-]</div>")
        markdown.contains("| [n](Nowhere.md) (missing page) |")
    }

    def "generated blocks stay inside their lists and quotes"() {
        given:
        def todo = "items:\n  - summary: Call\n    status: completed"

        when:
        def markdown = render("- ```todo\n" + todo.indent(2) + "  ```\n- next\n\n> ```parameter\n> x: 1\n> ```\n> after\n")

        then:
        markdown.contains("- - [x] Call (completed)\n- next")
        markdown.contains("> | Parameter | Default |\n> | --- | --- |\n> | x | 1 |\n>\n> after")
    }

    def "drawings show their labels, and diagrams keep their source"() {
        when:
        def markdown = render(fence("excalidraw", '{"elements":[{"type":"text","text":"Gateway"}]}') +
                "\n" + fence("mermaid", "graph TD\n  A --> B"))

        then:
        markdown.contains("Text labels:_\n- Gateway")
        markdown.contains("```mermaid\ngraph TD\n  A --> B\n```")
    }

    def "a schema block becomes a table without empty columns"() {
        when:
        def markdown = render(fence("database-metadata",
                "table:\n  name: pet\ncolumns:\n  name:\n    db-type: VARCHAR"))

        then:
        markdown.contains("**pet**\n\n| Column | DB type |\n| --- | --- |\n| name | VARCHAR |")
    }
}
