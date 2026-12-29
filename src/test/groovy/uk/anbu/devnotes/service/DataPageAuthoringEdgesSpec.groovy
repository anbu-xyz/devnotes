package uk.anbu.devnotes.service

import org.springframework.web.server.ResponseStatusException
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.DataPageAuthoringService.BlockSpec
import uk.anbu.devnotes.service.DataPageAuthoringService.ParameterValue

import java.nio.file.Files
import java.nio.file.Path

/** What the page authoring refuses, and how it treats unusual pages. */
class DataPageAuthoringEdgesSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) {
        getDocsDirectory() >> { docs.toString() }
        getSqlMaxRows() >> 10
        getDataSourceConfig("db") >> new ConfigService.DataSourceConfig("db", "jdbc:h2:mem:authoring", "sa", "", true)
        getDataSourceConfig(_) >> null
    }
    def rates = Stub(ExchangeRateService)
    def pages = new DataPageService(config, rates)
    def service = new DataPageAuthoringService(config, rates, new EditLockService(), pages)

    private static BlockSpec block(Map with = [:]) {
        def values = [name: "one", datasource: "db", query: "SELECT 1 AS n"] + with
        new BlockSpec(values.heading, values.name, values.description, values.datasource, values.query,
                values.parameters)
    }

    private static int status(Closure action) {
        try {
            action()
        } catch (ResponseStatusException e) {
            return e.statusCode.value()
        }
        return 200
    }

    def "a page can be made bare, and takes its title from the file"() {
        when:
        service.create("sub/bare.md", " ", " ", [], null)
        service.create("titled.md", "A title", "About it", ["one tag"], [block(heading: "H")])

        then:
        Files.readString(docs.resolve("sub/bare.md")) == "---\nagent: true\n---\n\n# bare\n"
        Files.readString(docs.resolve("titled.md")).contains("## H")
    }

    def "a page is refused for #why"() {
        expect:
        status { service.create(path, null, null, tags, []) } == 400

        where:
        why                | path          | tags
        "a bad tag"        | "a.md"        | ["ok", "#no"]
        "a missing tag"    | "a.md"        | [null]
        "no path"          | " "           | []
        "no .md"           | "a.txt"       | []
        "a hidden folder"  | ".git/a.md"   | []
        "a padded name"    | " a/b.md"     | []
        "an empty part"    | "a//b.md"     | []
        "a reserved sign"  | "a?.md"       | []
        "a control sign"   | "a\tb.md"     | []
    }

    def "a block is refused for #why"() {
        given:
        service.create("p.md", null, null, null, [])

        expect:
        status { service.add("p.md", spec) } == expected

        where:
        why                        | spec                                                           || expected
        "nothing given"            | null                                                           || 400
        "no name"                  | block(name: null)                                              || 400
        "a generated name"         | block(name: "block-2")                                         || 400
        "no query"                 | block(query: " ")                                              || 400
        "no datasource"            | block(datasource: null)                                        || 400
        "a bad parameter name"     | block(parameters: ["1x": new ParameterValue(1, null)])         || 400
        "a missing parameter"      | block(parameters: ["a": null])                                 || 400
        "a nested value"           | block(parameters: ["a": new ParameterValue([[1]], null)])      || 400
        "an object value"          | block(parameters: ["a": new ParameterValue([k: 1], null)])     || 400
        "an empty list"            | block(parameters: ["a": new ParameterValue([], null)])         || 400
        "a null in a list"         | block(parameters: ["a": new ParameterValue([null], null)])     || 400
        "an unknown datasource"    | block(datasource: "nope")                                      || 422
    }

    def "a block cannot follow an unclosed fence"() {
        given:
        Files.writeString(docs.resolve("p.md"), "---\nagent: true\n---\n\n~~~\nopen\n")

        expect:
        status { service.add("p.md", block()) } == 422
    }

    def "a change keeps the page's line breaks and quoting"() {
        given:
        Files.writeString(docs.resolve("p.md"), ("---\nagent: true\n---\n\n> ```data\n> name: one\n"
                + "> source: db\n> query: SELECT CAST(:a AS INT) AS n\n> parameters:\n>   a: {value: 1}\n> ```\n")
                .replace("\n", "\r\n"))

        when:
        service.change("p.md", "one", new BlockSpec(null, null, "Changed", null, "SELECT 2 AS n", [:]))
        def saved = Files.readString(docs.resolve("p.md"))

        then:
        saved.contains("> description: Changed\r\n") || saved.contains("> description: \"Changed\"\r\n")
        !saved.contains("parameters")
        !(saved.replace("\r\n", "") =~ /\n/)

        expect:
        status { service.change("p.md", "one", new BlockSpec("H", null, null, null, null, null)) } == 400
        status { service.change("p.md", "one", new BlockSpec(null, "two", null, null, null, null)) } == 400
    }

    def "a block that cannot be read cannot be changed"() {
        given:
        Files.writeString(docs.resolve("p.md"), "---\nagent: true\n---\n\n```data\nname: [x\n```\n")

        expect:
        status { service.change("p.md", "block-1", block(name: null)) } == 422
    }
}
