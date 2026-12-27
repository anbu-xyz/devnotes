package uk.anbu.devnotes.markdown.code

import org.commonmark.node.HtmlBlock
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.code.datablock.ParameterRegistry
import uk.anbu.devnotes.module.GroovyRenderer
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.DatasourceConfigResolver
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Path

class CodeBlockTransformerSpec extends Specification {

    @TempDir
    Path docs

    GroovyRenderer groovy = Mock()
    DatabaseMetadataBlockTranslator metadata = Mock()

    private String render(String markdown, Map overrides = [:]) {
        def document = Parser.builder().build().parse(markdown)
        CodeBlockTransformer.builder()
                .markdownFile(new MarkdownFile(docs, "page.md"))
                .groovyRenderer(groovy)
                .configService(Stub(ConfigService))
                .dataSourceConfigResolver(overrides.resolver as DatasourceConfigResolver)
                .parameterRegistry(new ParameterRegistry())
                .databaseMetadataBlockTranslator(metadata)
                .build()
                .transform(document)
        HtmlRenderer.builder().build().render(document)
    }

    private static String fence(String type, String body) {
        "```$type\n$body\n```\n"
    }

    def "renders the #type block and hides its source"() {
        expect:
        def html = render(fence(type, body))
        html.contains("language-$hidden")
        html.contains(expected)

        where:
        type        | body                  | hidden             | expected
        "data"      | "query: SELECT 1"     | "hidden-data"      | "not specified in data block"
        "rest"      | "method: GET"         | "hidden-rest"      | "rest-block-error"
        "mermaid"   | "graph TD; A-->B"     | "hidden-mermaid"   | "mermaid"
        "plantuml"  | "A -> B"              | "hidden-plantuml"  | "/plantumlContent?content=A"
        "todo"      | "- [ ] task"          | "hidden-todo"      | "task"
        "parameter" | "name: value"         | "hidden-parameter" | "value"
    }

    def "leaves other code blocks untouched, including nested ones"() {
        expect:
        render("> " + fence("java", "int x;").replace("\n", "\n> ")).contains('class="language-java"')
    }

    def "puts the groovy result after the block"() {
        given:
        groovy.renderResultWrapped(*_) >> Optional.of(new Text("RESULT"))

        when:
        def html = render(fence("groovy-exec", "1 + 1"))

        then:
        html.contains("hidden-groovy-exec")
        html.indexOf("RESULT") > html.indexOf("hidden-groovy-exec")
    }

    def "reports a groovy result that cannot be rendered"() {
        given:
        groovy.renderResultWrapped(*_) >> Optional.empty()

        expect:
        render(fence("groovy-exec", "1 + 1")).contains("Error: Unable to render Groovy result")
    }

    def "a database-metadata block shows the translator's result or its error"() {
        given:
        metadata.translate(*_) >>> [Optional.of(new HtmlBlock(literal: "TABLES"))] >> { throw new IllegalStateException("no database") }

        expect:
        render(fence("database-metadata", "a: 1")).contains("TABLES")
        render(fence("database-metadata", "a: 1")).contains("Error rendering database-metadata block: no database")
    }

    def "a failing data block shows the error instead of failing the page"() {
        given:
        def resolver = { String name -> throw new IllegalStateException("config unreadable") } as DatasourceConfigResolver

        when:
        def html = render(fence("data", "source: db\nquery: SELECT 1") + "\nafter", [resolver: resolver])

        then:
        html.contains("Error rendering SQL result: config unreadable")
        html.contains("after")
    }

    def "an invalid parameter block shows an error"() {
        expect:
        render(fence("parameter", "[unclosed")).toLowerCase().contains("error")
    }
}
