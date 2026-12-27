package uk.anbu.devnotes.markdown.code

import org.commonmark.parser.Parser
import org.jsoup.Jsoup
import spock.lang.PendingFeature
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.code.datablock.YamlCodeblockConfig
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.DatasourceConfigResolver
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

class DataBlockTranslatorFailureSpec extends Specification {

    static final String URL = "jdbc:h2:mem:datablockfailures;DB_CLOSE_DELAY=-1"

    @TempDir
    Path docs

    @Shared
    def resolver = { String name ->
        name == "db" ? new ConfigService.DataSourceConfig(name, URL, "sa", "") : null
    } as DatasourceConfigResolver

    def setupSpec() {
        DriverManager.getConnection(URL, "sa", "").withCloseable {
            def sql = it.createStatement()
            sql.execute("DROP TABLE IF EXISTS t")
            sql.execute("CREATE TABLE t (id INT, name VARCHAR(20), amount DECIMAL(10,2), doc BLOB, empty VARCHAR(5))")
            sql.execute("INSERT INTO t VALUES (1, 'Alice', 1234.50, X'0102', NULL)")
            sql.execute("INSERT INTO t VALUES (2, 'Bob', NULL, NULL, NULL)")
        }
    }

    private DataBlockTranslator translator(DatasourceConfigResolver using = resolver) {
        new DataBlockTranslator(using, Stub(ConfigService), null, null)
    }

    private MarkdownFile page(String name = "page.md") {
        new MarkdownFile(docs, name)
    }

    private def render(String yaml, MarkdownFile file = null) {
        Jsoup.parse(translator().renderDataBlock(yaml, file).get().literal)
    }

    private static String query(String sql, String extra = "") {
        "source: db\nquery: \"$sql\"\n$extra"
    }

    private List<Path> cacheFiles() {
        Files.list(docs).withCloseable { it.toList() }.findAll { it.toString().endsWith(".output") }
    }

    @PendingFeature(reason = "the error block is cached, so it is still shown after the database recovers")
    def "a failed query is not cached"() {
        when:
        render(query("SELECT * FROM no_such_table"), page())

        then:
        cacheFiles() == []
    }

    def "a missing resolver reports the datasource as not configured"() {
        expect:
        translator(null).renderDataBlock(query("SELECT 1"), null).get().literal.contains("not configured")
    }

    def "a cache that cannot be read is reported on the page"() {
        given:
        def yaml = query("SELECT name, id FROM t ORDER BY id")
        render(yaml, page())
        def cache = cacheFiles()[0]
        Files.delete(cache)
        Files.createDirectory(cache)

        expect:
        render(yaml, page()).text() == "Error: Unable to read existing output file"
    }

    def "a cache that cannot be written does not lose the result"() {
        expect:
        render(query("SELECT name, id FROM t"), page("no/such/folder/page.md")).text().contains("Alice")
    }

    def "deleting a cache removes only that file and tolerates missing values"() {
        given:
        render(query("SELECT name, id FROM t"), page())
        def checksum = cacheFiles()[0].fileName.toString().split("\\.")[1]

        when:
        DataBlockTranslator.deleteCache(null, checksum)
        DataBlockTranslator.deleteCache(page(), null)

        then:
        cacheFiles().size() == 1

        when:
        DataBlockTranslator.deleteCache(page(), checksum)

        then:
        cacheFiles() == []
    }

    def "no rows renders an empty block"() {
        expect:
        render(query("SELECT * FROM t WHERE id = 99")).body().html() == "<span></span>"
    }

    def "columns that are entirely null are dropped"() {
        expect:
        render(query("SELECT id, empty, name FROM t")).select("th")*.text() == ["ID", "NAME"]
    }

    def "a combined single column shows nulls and the row limit"() {
        expect:
        render(query("SELECT CASE WHEN id = 1 THEN 'x' END AS v FROM t ORDER BY id")).text().contains("x, (null)")
        render(query("SELECT id FROM t ORDER BY id", "options:\n  row-limit: 1\n")).text().contains("max limit reached (1)")
    }

    def "formats nulls, blobs and decimals, ignoring an invalid number format"() {
        when:
        def text = render(query("SELECT id, amount, doc FROM t ORDER BY id",
                "column-formats:\n  ID:\n    number-format: \"#.#.#\"\n")).text()

        then:
        text.contains("1,234.50")
        text.contains("<blob, 2 bytes>")
        text.contains("(null)")
    }

    def "row count is shown for large results unless hidden, also when transposed: #extra"() {
        expect:
        render(query("SELECT id, name FROM t", "hide-row-count-when-less-than: 1\n$extra"))
                .text().contains("Total rows: 2") == shown

        where:
        extra                                       | shown
        ""                                          | true
        "hide-row-count: true\n"                    | false
        "transpose: true\n"                         | true
        "transpose: true\nhide-row-count: true\n"   | false
    }

    def "a #type parameter is converted before querying"() {
        given:
        def yaml = query("SELECT id, name FROM t WHERE id = :p", "parameters:\n  p:\n    value: $value\n    type: $type\n")

        expect:
        render(yaml).text().contains("Alice")

        where:
        type       | value
        "int"      | 1
        "long"     | 1
        "double"   | 1
        "decimal"  | 1
        "unknown"  | 1
        "int"      | '"1"'
        "bigint"   | '"1"'
        "float"    | '"1"'
        "unknown"  | '"1"'
    }

    def "a value that does not match its #type type falls back to text"() {
        given:
        def yaml = query("SELECT id, name FROM t WHERE name = :p", "parameters:\n  p:\n    value: Alice\n    type: $type\n")

        expect:
        render(yaml).text().contains("Alice")

        where:
        type << ["int", "long", "double", "decimal"]
    }

    def "an invalid #type value is reported as a query error"() {
        given:
        def yaml = query("SELECT * FROM t WHERE CURRENT_TIMESTAMP > :p", "parameters:\n  p:\n    value: soon\n    type: $type\n")

        expect:
        render(yaml).select(".data-block-sql-error").size() == 1

        where:
        type << ["date", "timestamp"]
    }

    def "a currency value that cannot be converted is shown as written: #value"() {
        when:
        def cell = render(query("SELECT '$value' AS \\\"\$amount\\\", id FROM t WHERE id = 1")).select("td.data-block-currency-error")

        then:
        cell.text() == value.trim()
        DataBlockTranslator.convertCurrencyValue(value, "USD").empty

        where:
        value << ["12", "USD ", "ZZZ 5", "GBP abc"]
    }

    def "an invalid currency number format falls back to two decimals"() {
        expect:
        render(query("SELECT 'USD 1234' AS \\\"\$amount\\\", id FROM t WHERE id = 1",
                "column-formats:\n  \$amount:\n    number-format: \"#.#.#\"\n")).text().contains("1,234.00")
    }

    def "currency conversion of blank and same-currency values"() {
        expect:
        DataBlockTranslator.convertCurrencyValue(null, "USD").empty
        DataBlockTranslator.convertCurrencyValue("  ", "USD").empty
        DataBlockTranslator.convertCurrencyValue("usd 2.5", "USD").get() == 2.5
        DataBlockTranslator.resolveTargetCurrency(null).empty
    }

    def "export rejects a block without a source or resolver"() {
        given:
        def config = new YamlCodeblockConfig(source: source, query: "SELECT 1")

        when:
        translator(null).executeQueryForExport(config, [:], null)

        then:
        thrown(IllegalArgumentException)

        where:
        source << [null, " ", "database/db"]
    }

    def "rebuilds a fenced block from the parsed node"() {
        given:
        def markdown = "~~~~data\nquery: x\n~~~~\n"

        expect:
        DataBlockTranslator.reconstructFence(Parser.builder().build().parse(markdown).firstChild) == markdown
    }
}
