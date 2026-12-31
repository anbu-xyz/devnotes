package uk.anbu.devnotes.service

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import org.springframework.web.server.ResponseStatusException
import spock.lang.AutoCleanup
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.RestHeaders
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
        getDataSourceConfig("nowhere") >> null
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

    def "the page sent to a caller has no REST headers, while the saved page keeps them"() {
        given:
        def rest = "url: http://x/y\nheaders:\n  Authorization: Bearer secret"
        def source = "---\nagent: true\n---\n[-v-] text\n\n> " + fence("rest", rest).stripTrailing().replace("\n", "\n> ") + "\n"
        Files.writeString(docs.resolve("p.md"), source)
        def pages = new DataPageService(config, Stub(ExchangeRateService))

        when:
        def sent = DataPageService.shared(pages.page("p.md")).content()

        then:
        !sent.contains("secret")
        !sent.contains("headers")
        sent.contains("[-v-] text")
        sent.contains("> url:")
        pages.page("p.md").content() == source
        pages.pages(null, "secret").isEmpty()
        pages.pages(null, "http://x/y")*.path() == ["p.md"]
    }

    def "REST blocks that cannot be read are not shown, and pages without headers are untouched"() {
        expect:
        !RestHeaders.strip(fence("rest", "Headers: [secret")).contains("secret")
        !RestHeaders.strip(fence("rest", "{url: x, Headers: {a: secret}}")).contains("secret")
        RestHeaders.strip(source) == source

        where:
        source << ["a\r\n\r\n```rest\r\nurl: x\r\n```\r\n", "```rest\njust text\n```\n", "headers: in prose\n"]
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

    def "a data block that cannot give rows says why: #source"() {
        expect:
        render(fence("data", source), MISSING).contains(expected)

        where:
        source                                                        || expected
        "source: [unclosed"                                           || "The block cannot be read"
        "query: SELECT 1"                                             || "needs both a source and a query"
        "source: nowhere\nquery: SELECT 1"                            || "Datasource not configured: nowhere"
        "source: pets\nquery: SELECT name FROM pet WHERE name = :who" || "No value for: who"
    }

    def "shows the description, the values used and how many rows there are"() {
        given:
        def page = fence("data", "source: pets\ndescription: Numbers\n" +
                "query: SELECT x FROM SYSTEM_RANGE(1, :top)\nparameters:\n  top:\n    value: 150\n    type: integer")

        when:
        def markdown = render(page, ALL)

        then:
        markdown.contains("Numbers")
        markdown.contains("Parameters: top = 150")
        markdown.contains("150 rows, showing the first 100.")
        !markdown.contains("| 101 |")
    }

    def "a REST block that cannot be used says so without quoting it: #source"() {
        when:
        def markdown = render(fence("rest", source), ALL)

        then:
        markdown.contains(expected)
        !markdown.contains("secret")

        where:
        source                     || expected
        "headers: [secret"         || "A REST block that cannot be read"
        "method: GET"              || "A REST block with no url"
        "url: ' '\nbody: secret"   || "A REST block with no url"
    }

    def "shows the chosen columns, nested values and nulls of a REST result, and keeps it when a refresh fails"() {
        given:
        server.stubFor(get(urlEqualTo("/nested")).willReturn(okJson('[{"a":{"b":1},"c":[2],"d":null,"e":"no"}]')))
        def page = fence("rest", "url: ${server.baseUrl()}/nested\noptions:\n  columns: [a, c, d]")

        expect:
        render(page, MISSING).contains('| {"b":1} | [2] | (null) |')

        when:
        server.stubFor(get(urlEqualTo("/nested")).willReturn(serverError()))
        def markdown = render(page, ALL)

        then:
        markdown.contains("HTTP 500")
        markdown.contains("(null)")
    }

    def "an empty REST result has no table"() {
        given:
        server.stubFor(get(urlEqualTo("/none")).willReturn(okJson("[]")))

        expect:
        render(fence("rest", "url: ${server.baseUrl()}/none"), MISSING).contains("0 rows.")
    }

    def "saved script output of type #type becomes #expected"() {
        given:
        def script = "output: ${type}\n---\nx\n"
        def cache = FileBasedCache.generateCacheFileName(new MarkdownFile(docs, "p.md"), script)
        Files.writeString(Path.of(cache), output)

        expect:
        render(fence("groovy-exec", script.stripTrailing())).contains(expected)

        where:
        type                    | output      || expected
        "text"                  | "a < b"     || "```text\na < b\n```"
        "csv-table"             | "1,2\n3"    || "| Column 1 | Column 2 |\n| --- | --- |\n| 1 | 2 |\n| 3 |"
        "csv-table-with-header" | "a,b\n1,2"  || "| a | b |\n| --- | --- |\n| 1 | 2 |"
        "markup"                | "<p>built</p>" || "built"
        "csv-table"             | ""          || "No output."
    }

    def "a script that does not save its output says so"() {
        expect:
        render(fence("groovy-exec", "cache-enabled: false\n---\nx")).contains("output is not saved")
    }

    def "blocks that cannot be read keep their source: #type #source"() {
        expect:
        render(fence(type, source)).contains(fence(type, source).stripTrailing())

        where:
        type                | source
        "todo"              | "items: [unclosed"
        "parameter"         | "[unclosed"
        "parameter"         | "{}"
        "database-metadata" | "columns: [unclosed"
        "excalidraw"        | "not a drawing"
    }

    def "shows an empty task list, task dates and descriptions"() {
        expect:
        render(fence("todo", "items: []")).contains("No tasks.")
        render(fence("todo", "items:\n  - summary: Ship\n    created: 2026-01-02\n    due: 2026-02-03\n" +
                "    description: |\n      one\n\n      two\n  - summary: Rest"))
                .contains("- [ ] Ship (created 2026-01-02, due 2026-02-03)\n  one\n\n  two\n- [ ] Rest")
    }

    def "shows a drawing from a file, and says when it cannot be read"() {
        given:
        Files.writeString(docs.resolve("d.excalidraw"),
                '{"elements":[{"type":"rectangle"},{"type":"text","text":"gone","isDeleted":true}]}')

        expect:
        render(fence("excalidraw", "d.excalidraw")).contains("Excalidraw drawing d.excalidraw, with no text labels.")
        render(fence("excalidraw", "missing.excalidraw")).contains("missing.excalidraw could not be read")
        render(fence("excalidraw", "../out.excalidraw")).contains("could not be read")
    }

    def "shows a view's indexes, keys, values and constraints"() {
        when:
        def markdown = render(fence("database-metadata", """\
table:
  name: orders
  type: view
  datasource: pets
  description: All orders
primary-key: [id]
indexes:
  - name: by_day
    columns: [day]
foreign-keys:
  - columns: [shop, day]
    references:
      table: days
      columns: [shop, day]
columns:
  id:
    db-type: INT
    nullable: false
    values:
      "1": first"""))

        then:
        markdown.contains("**orders** (view), datasource pets: All orders")
        markdown.contains("| id | INT | 1 = first | PK, NOT NULL |")
        markdown.contains("Indexes: ")
        markdown.contains("Foreign keys: ")
    }
}
