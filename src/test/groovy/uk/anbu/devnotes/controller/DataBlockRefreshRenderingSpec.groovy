package uk.anbu.devnotes.controller

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.code.datablock.YamlCodeblockConfig
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.ExchangeRateService

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime

/** Refreshing and editing data blocks against a real in-memory database. */
class DataBlockRefreshRenderingSpec extends Specification {

    static final String YAML = "source: env/db\nquery: SELECT CAST(:who AS VARCHAR) AS name\n"

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) {
        getDocsDirectory() >> { docs.toString() }
        getSqlMaxRows() >> 10
        getDataSourceConfig("db") >> new ConfigService.DataSourceConfig("db", "jdbc:h2:mem:refresh", "sa", "", true)
    }
    ExchangeRateService rates = Stub(ExchangeRateService) { getVersion() >> 0L }
    def controller = new DataBlockRefreshController(config, rates)

    private static String id(String yaml, Map params) {
        new ObjectMapper(new YAMLFactory()).readValue(yaml, YamlCodeblockConfig)
                .checksum(params + [__exchangeRatesVersion: 0L])
    }

    private void page(String yaml) {
        Files.writeString(docs.resolve("p.md"), "```data\n${yaml}```\n")
    }

    def "a refreshed block is queried again with the given parameters"() {
        given:
        page(YAML)

        when:
        def response = controller.renderFragment(
                [markdownFile: "p.md", datablockId: id(YAML, [who: "Ann"]), params: [who: "Ann", filename: "p.md"]])

        then:
        response.statusCode.value() == 200
        response.body.contains("Ann")
    }

    def "a fragment request that cannot be served says why: #request"() {
        given:
        page(YAML)

        expect:
        controller.renderFragment(request).statusCode.value() == status

        where:
        request                                                  || status
        [markdownFile: " ", datablockId: "x"]                    || 400
        [markdownFile: "p.md", datablockId: " "]                 || 400
        [markdownFile: "p.md", datablockId: "x", params: "no"]   || 400
        [markdownFile: "gone.md", datablockId: "x"]              || 400
        [markdownFile: "p.md", datablockId: "unknown"]           || 404
    }

    def "a block with unreadable YAML is passed over"() {
        given:
        page("source: [unclosed\n")

        expect:
        controller.renderFragment([markdownFile: "p.md", datablockId: "x"]).statusCode.value() == 404
    }

    def "an edit runs the new query with the page's URL parameters"() {
        given:
        Files.writeString(docs.resolve("p.md"),
                "```data\nsource: [bad\n```\n\n```data\n${YAML}```\n")
        def later = LocalDateTime.now().plusMinutes(1).format(DataBlockRefreshController.TS_FMT)

        when:
        def response = controller.editBlock([markdownFile: "p.md", blockId: id(YAML, [who: "Bo"]),
                newContent: "source: env/db\nquery: SELECT CAST(:who AS VARCHAR) AS changed",
                fileLastModified: later, urlParams: [who: "Bo", filename: "p.md", edit: "true", none: null]])

        then:
        response.statusCode.value() == 200
        response.body.contains("CHANGED")
        response.body.contains("Bo")
        response.headers.getFirst("X-File-Last-Modified") != null
        Files.readString(docs.resolve("p.md")).contains("AS changed\n```")
    }

    def "an edit outside the docs folder is refused"() {
        expect:
        controller.editBlock([markdownFile: "../p.md", blockId: "x", newContent: "y"]).statusCode.value() == 500
    }
}
