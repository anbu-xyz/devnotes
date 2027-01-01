package uk.anbu.devnotes.markdown

import com.fasterxml.jackson.databind.ObjectMapper
import org.jsoup.Jsoup
import spock.lang.Specification
import uk.anbu.devnotes.markdown.code.datablock.YamlCodeblockConfig

import java.nio.file.Files
import java.nio.file.Path

/** The quick help in the block editor is written by hand: it must not fall behind the options. */
class DataBlockHelpSpec extends Specification {

    def "the block editor's help names every option of #type.simpleName"() {
        given:
        def page = Jsoup.parse(Files.readString(Path.of("src/main/jte/render/markdown.jte")))
        def described = page.select("#block-editor-help dt code")*.text().collect { it.tokenize('.').last() }
        def mapper = new ObjectMapper()
        def options = mapper.deserializationConfig.introspect(mapper.constructType(type)).findProperties()*.name

        expect:
        !options.empty
        options - described == []

        where:
        type << [YamlCodeblockConfig, YamlCodeblockConfig.SqlOptions, YamlCodeblockConfig.SqlParameter,
                 YamlCodeblockConfig.ColumnFormatConfig]
    }
}
