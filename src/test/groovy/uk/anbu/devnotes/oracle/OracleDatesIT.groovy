package uk.anbu.devnotes.oracle

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.jsoup.Jsoup
import org.springframework.mock.web.MockHttpServletResponse
import org.testcontainers.oracle.OracleContainer
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.controller.DataBlockExportController
import uk.anbu.devnotes.markdown.code.DataBlockTranslator
import uk.anbu.devnotes.markdown.code.datablock.YamlCodeblockConfig
import uk.anbu.devnotes.mdtransform.block.ParameterRegistry
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.DatasourceConfigResolver
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** How Oracle's date and time types are shown by data blocks. Needs Docker: mvn verify -Poracle */
class OracleDatesIT extends Specification {

    static {
        // the application sets this before any Oracle connection is made
        System.setProperty("oracle.jdbc.J2EE13Compliant", "true")
    }

    @Shared
    OracleContainer oracle = new OracleContainer("gvenzl/oracle-free:slim-faststart")
            .withStartupTimeout(Duration.ofMinutes(8))

    @TempDir
    Path tempDir

    def setupSpec() {
        oracle.start()
    }

    def cleanupSpec() {
        oracle.stop()
    }

    private ConfigService.DataSourceConfig datasource() {
        new ConfigService.DataSourceConfig("ora", oracle.jdbcUrl, oracle.username, oracle.password)
    }

    private DataBlockTranslator translator() {
        def resolver = { String name -> datasource() } as DatasourceConfigResolver
        def config = Stub(ConfigService) { getSqlMaxRows() >> 100 }
        new DataBlockTranslator(resolver, config, new ParameterRegistry(), null)
    }

    private static String block(String query, String extra = "") {
        "source: ora\nquery: |\n  ${query}\n${extra}"
    }

    private static YamlCodeblockConfig parse(String yaml) {
        new ObjectMapper(new YAMLFactory()).readValue(yaml, YamlCodeblockConfig)
    }

    private List<String> cells(String yaml, String page = "page.md") {
        def html = translator().renderDataBlock(yaml, new MarkdownFile(tempDir, page)).get().literal
        Jsoup.parse(html).select("td")*.text()
    }

    def "#type is shown as #expected"() {
        when:
        def shown = cells(block("select ${expression} as v, 'x' as other from dual"))

        then:
        shown.first() == expected

        where:
        type                       | expression                                                || expected
        "DATE without a time"      | "DATE '2024-03-15'"                                       || "2024-03-15"
        "DATE with a time"         | "TO_DATE('2024-03-15 14:30:00', 'YYYY-MM-DD HH24:MI:SS')" || "2024-03-15 14:30:00"
        "TIMESTAMP, whole seconds" | "TIMESTAMP '2024-03-15 14:30:00'"                         || "2024-03-15 14:30:00"
        "TIMESTAMP with fraction"  | "TIMESTAMP '2024-03-15 14:30:00.123456'"                  || "2024-03-15 14:30:00.123456"
        "TIMESTAMP with offset"    | "TIMESTAMP '2024-03-15 14:30:00 +05:30'"                  || "2024-03-15 14:30:00 +05:30"
        "TIMESTAMP with zone name" | "TIMESTAMP '2024-03-15 14:30:00 Europe/London'"           || "2024-03-15 14:30:00 Europe/London"
        "empty DATE"               | "CAST(NULL AS DATE)"                                      || "(null)"
    }

    def "a time that this machine's clocks skip is shown as stored"() {
        given:
        def zone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))

        expect:
        cells(block("select TO_DATE('2024-03-31 01:30:00', 'YYYY-MM-DD HH24:MI:SS') as v, 'x' as other from dual"))
                .first() == "2024-03-31 01:30:00"

        cleanup:
        TimeZone.setDefault(zone)
    }

    def "a local time zone timestamp is shown as a date and time"() {
        expect:
        cells(block("select CAST(TIMESTAMP '2024-03-15 14:30:00' AS TIMESTAMP WITH LOCAL TIME ZONE) as v, 'x' as other from dual"))
                .first() == "2024-03-15 14:30:00"
    }

    def "an interval is shown as its value"() {
        when:
        def shown = cells(block("select ${expression} as v, 'x' as other from dual")).first()

        then:
        shown ==~ /[-+0-9 :.]+/

        where:
        expression << ["INTERVAL '2 03:04:05' DAY TO SECOND", "INTERVAL '1-6' YEAR TO MONTH"]
    }

    def "rows read back from the saved result look the same"() {
        given:
        def yaml = block("select DATE '2024-03-15' as d, TIMESTAMP '2024-03-15 14:30:00 +05:30' as t from dual")

        expect:
        cells(yaml) == cells(yaml)
    }

    def "date and timestamp parameters match Oracle values"() {
        given:
        def yaml = block("select 'found' as v, 'x' as other from dual where DATE '2024-03-15' = :d " +
                "and TIMESTAMP '2024-03-15 14:30:00' = :t",
                "parameters:\n  d:\n    value: '2024-03-15'\n    type: date\n" +
                        "  t:\n    value: '2024-03-15T14:30:00'\n    type: timestamp\n")

        expect:
        cells(yaml).first() == "found"
    }

    def "the agent API gets the same text as the page"() {
        when:
        def result = translator().fetch(parse(block("select DATE '2024-03-15' as d from dual")),
                new MarkdownFile(tempDir, "api.md"), [:], true, true)

        then:
        result.rows() == [["2024-03-15"]]
    }

    def "Excel export writes dates as the page shows them"() {
        given:
        def yaml = block("select DATE '2024-03-15' as d, TIMESTAMP '2024-03-15 14:30:00 +05:30' as t from dual")
        Files.writeString(tempDir.resolve("export.md"), "```data\n${yaml}```\n")
        def config = Stub(ConfigService) {
            getDocsDirectory() >> tempDir.toString()
            getDataSourceConfig("ora") >> datasource()
            getSqlMaxRows() >> 100
        }
        def response = new MockHttpServletResponse()

        when:
        new DataBlockExportController(config, null).exportExcel(
                [markdownFile: "export.md",
                 datablockId : parse(yaml).checksum([__exchangeRatesVersion: 0L])], response)
        def row = WorkbookFactory.create(new ByteArrayInputStream(response.contentAsByteArray))
                .getSheetAt(0).getRow(1)

        then:
        row.getCell(0).stringCellValue == "2024-03-15"
        row.getCell(1).stringCellValue == "2024-03-15 14:30:00 +05:30"
    }
}
