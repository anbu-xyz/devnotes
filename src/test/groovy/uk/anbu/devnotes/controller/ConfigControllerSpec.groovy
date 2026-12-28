package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.jsoup.Jsoup
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigServiceImpl
import uk.anbu.devnotes.service.EncryptionService

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post

class ConfigControllerSpec extends Specification {

    @TempDir
    Path docs

    ConfigServiceImpl config
    ConfigController controller

    def setup() {
        Files.createDirectories(docs.resolve("config"))
        Files.writeString(docs.resolve("config/datasource.yaml"),
                "locked:\n  url: jdbc:a\n  username: sa\n  password: ''\n"
                        + "open:\n  url: jdbc:b\n  username: sa\n  password: ''\n  readOnly: false\n")
        config = new ConfigServiceImpl(new EncryptionService())
        config.docsDirectory = docs.toString()
        config.init()
        controller = new ConfigController(
                TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")),
                        Paths.get("target/jte-test-classes"), ContentType.Html),
                config)
    }

    private boolean checked(String name) {
        Jsoup.parse(controller.configPage().body)
                .selectFirst("input[type=checkbox][name='datasources[${name}].readOnly']")
                .hasAttr("checked")
    }

    def "the page shows which datasources are read only"() {
        expect:
        checked("locked")
        !checked("open")
    }

    def "checking and unchecking the box is saved"() {
        when: "a checked box posts true before the hidden false; an unchecked one posts only false"
        MockMvcBuilders.standaloneSetup(controller).build().perform(post("/config")
                .param("sqlMaxRows", "100")
                .param("chromeDriverLocation", "")
                .param("datasources[locked].readOnly", "false")
                .param("datasources[open].readOnly", "true", "false"))

        then:
        !config.getDataSourceConfig("locked").readOnly()
        config.getDataSourceConfig("open").readOnly()
    }
}
