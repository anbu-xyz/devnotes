package uk.anbu.devnotes.markdown.code

import com.fasterxml.jackson.databind.ObjectMapper
import org.jsoup.Jsoup
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.code.datablock.ColumnFormatter
import uk.anbu.devnotes.markdown.code.datablock.YamlCodeblockConfig
import uk.anbu.devnotes.mdtransform.block.ParameterRegistry
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.DatasourceConfigResolver
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Path

class DataBlockColumnFormatterSpec extends Specification {

    @TempDir
    Path tempDir

    def render(String yaml) {
        def resolver = { String name ->
            new ConfigService.DataSourceConfig(name, "jdbc:h2:mem:formatters;DB_CLOSE_DELAY=-1", "sa", "")
        } as DatasourceConfigResolver
        def config = Stub(ConfigService) { getSqlMaxRows() >> 100 }
        def translator = new DataBlockTranslator(resolver, config, new ParameterRegistry(), null)
        def html = translator.renderDataBlock("source: ds\n" + yaml, new MarkdownFile(tempDir, "page.md")).get().literal
        Jsoup.parse(html)
    }

    def "a link keeps the number as shown and puts the raw value in the address"() {
        when:
        def doc = render('''
query: select 1234567.5 as object_id, 'x' as other
column-formats:
  OBJECT_ID:
    number-format: "#,##0.00"
    link: "http://uat.view.com?object_id={value}"
''')
        def link = doc.selectFirst("td a")

        then:
        link.text() == "1,234,567.50"
        link.attr("href") == "http://uat.view.com?object_id=1234567.5"
        link.attr("target") == "_blank"
        link.attr("rel") == "noopener noreferrer"
    }

    def "a template can use other columns and can be linked"() {
        when:
        def doc = render('''
query: select 'a b&c' as name, 'open' as status, cast(null as varchar) as note, 1 as id union all select 'd', 'shut', 'n', 2
column-formats:
  name:
    template: "{value} ({Status}){note} {missing} $1"
    link: "/find?q={name}&s={status}&n={note}"
''')
        def link = doc.selectFirst("td a")

        then:
        link.text() == 'a b&c (open) {missing} $1'
        link.attr("href") == "/find?q=a%20b%26c&s=open&n="
    }

    def "a single column with a formatter is shown as a table with a link in each row"() {
        when:
        def doc = render('''
query: select 'https://a.example/x?y=1' as url union all select 'javascript:alert(1)' union all select null
column-formats:
  url:
    link: "{value}"
''')

        then:
        doc.select("table.data-block-table a")*.attr("href") == ["https://a.example/x?y=1"]
        doc.select("td")*.text().containsAll(["javascript:alert(1)", "(null)"])
    }

    def "JSON is indented and other text is left as it is"() {
        when:
        def doc = render('''
transpose: true
query: select '{"a":0.10000000000000000001,"b":["<x>"]}' as payload, 'not json' as other
column-formats:
  payload:
    format: json-pretty
  other:
    format: json-pretty
''')

        then:
        def pretty = doc.selectFirst("pre.data-block-json").wholeText()
        pretty.contains('"a" : 0.10000000000000000001')
        pretty.contains('"<x>"')
        pretty.contains("\n")
        doc.select("td")*.text().contains("not json")
    }

    def "only objects and arrays without trailing text count as JSON"() {
        expect:
        ColumnFormatter.prettyJson(text).isEmpty()

        where:
        text << ["12", "", "{} x", "{"]
    }

    def "only web, mail and same-site addresses are linked"() {
        expect:
        ColumnFormatter.link(address, { Optional.empty() }).isPresent() == safe

        where:
        address               | safe
        "HTTP://a"            | true
        "https://a"           | true
        "mailto:a@b.c"        | true
        "/page"               | true
        "//evil.example"      | false
        "/\\evil.example"     | false
        "javascript:alert(1)" | false
        "data:text/html,x"    | false
        "page.md"             | false
    }

    def "unused formatter settings do not change a block's id"() {
        expect:
        new ObjectMapper().writeValueAsString(new YamlCodeblockConfig.ColumnFormatConfig()) == '{"number-format":null}'
    }

    def "an empty columns-to-exclude key excludes nothing"() {
        when:
        def doc = render('''
columns-to-exclude:
query: select 1 as id, 'x' as name
''')

        then:
        doc.select("th")*.text() == ["ID", "NAME"]
    }
}
