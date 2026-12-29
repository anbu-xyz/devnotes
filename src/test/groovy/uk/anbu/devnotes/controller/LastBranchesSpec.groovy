package uk.anbu.devnotes.controller

import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.markdown.TodoCreatedDateFiller
import uk.anbu.devnotes.service.ConfigServiceImpl
import uk.anbu.devnotes.service.EncryptionService

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

class LastBranchesSpec extends Specification {

    @TempDir
    Path docs

    def "a deleted datasource is dropped with its fields, and the rest are saved"() {
        given:
        def config = new ConfigServiceImpl(new EncryptionService())
        config.docsDirectory = docs.toString()
        config.init()
        def controller = new ConfigController(TestTemplates.ENGINE, config)
        controller.updateConfig(["datasources[a].url": "u", "datasources[b].url": "v"], null)

        when:
        controller.updateConfig(["datasources[a].url": "u", "datasources[b].url": "w", "datasources[b]x.url": "1",
                                 "other.url": "2", "datasources[a]": "3", chromeDriverLocation: ""], ["a"])
        controller.updateConfig([:], [])

        then:
        config.dataSources.keySet() == ["b"] as Set
        config.getDataSourceConfig("b").url() == "w"
    }

    def "a created date is added to each item that lacks one: #yaml"() {
        given:
        def markdown = "```todo\n" + yaml + "\n```\n"

        when:
        def filled = TodoCreatedDateFiller.fillMissingCreatedDates(markdown, LocalDate.of(2025, 1, 2))

        then:
        filled.count("created: 2025-01-02") == added

        where:
        yaml                                                          || added
        "title: t"                                                    || 0
        "items:\ntitle: t"                                            || 0
        "items:\n  -\n    summary: a\n\n  - summary: b"               || 2
        "items:\n  - summary: a\n    created: 2024-01-01\n  - summary: b" || 1
        "items:\n  - summary: a\n    tags:\n      - x\nitems:\n  - y" || 2
        "items:\n  - summary: a\nother: 1\n  - z"                     || 1
    }
}
