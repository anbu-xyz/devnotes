package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.jsoup.Jsoup
import org.springframework.http.HttpStatus
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigServiceImpl
import uk.anbu.devnotes.service.EncryptionService

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class EncryptionKeyControllerSpec extends Specification {

    static final String PASSPHRASE = "correct horse battery"
    static final String OTHER = "a different passphrase"

    @TempDir
    Path docs

    EncryptionService encryption
    ConfigServiceImpl config
    EncryptionKeyController controller

    def setup() {
        Files.createDirectories(docs.resolve("config"))
        Files.writeString(passwords(), "db:\n  url: \"jdbc:h2:mem:x\"\n  username: sa\n  password: s3cret\n")
        start()
    }

    /** Builds the services afresh, as after an application restart. */
    private void start() {
        encryption = new EncryptionService()
        config = new ConfigServiceImpl(encryption)
        config.docsDirectory = docs.toString()
        config.init()
        controller = new EncryptionKeyController(
                TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")),
                        Paths.get("target/jte-test-classes"), ContentType.Html),
                encryption, config)
    }

    private Path passwords() {
        docs.resolve("config/datasource.yaml")
    }

    private String password() {
        config.getDataSourceConfig("db").password()
    }

    private static String text(def response) {
        Jsoup.parse(response.body).text()
    }

    def "setting a passphrase encrypts the saved passwords"() {
        when:
        def response = controller.setEncryptionKey(PASSPHRASE, null)

        then:
        response.statusCode == HttpStatus.FOUND
        response.headers.getFirst("Location") == "/config/encryption-key"
        !Files.readString(passwords()).contains("s3cret")
        Files.readString(passwords()).contains("ENC(")
        password() == "s3cret"
    }

    def "the same passphrase reads the passwords after a restart"() {
        given:
        controller.setEncryptionKey(PASSPHRASE, null)
        start()

        when:
        def response = controller.setEncryptionKey(PASSPHRASE, "/markdown?filename=a.md")

        then:
        response.headers.getFirst("Location") == "/markdown?filename=a.md"
        password() == "s3cret"
    }

    def "a wrong passphrase changes nothing on disk and is not kept"() {
        given:
        controller.setEncryptionKey(PASSPHRASE, null)
        def saved = Files.readString(passwords())
        start()

        when:
        def response = controller.setEncryptionKey(OTHER, null)

        then:
        response.statusCode == HttpStatus.OK
        text(response).contains("passphrase is incorrect")
        !encryption.keySet
        Files.readString(passwords()) == saved
    }

    def "a wrong passphrase leaves the datasources loaded"() {
        given:
        controller.setEncryptionKey(PASSPHRASE, null)
        start()

        when:
        controller.setEncryptionKey(OTHER, null)

        then:
        config.getDataSourceConfig("db") != null
    }

    def "changing the passphrase keeps the passwords readable"() {
        given:
        controller.setEncryptionKey(PASSPHRASE, null)

        when:
        def response = controller.changeEncryptionKey(OTHER, null)
        start()
        controller.setEncryptionKey(OTHER, null)

        then:
        response.statusCode == HttpStatus.FOUND
        password() == "s3cret"
    }

    def "changing is refused until the current passphrase has been entered"() {
        given:
        controller.setEncryptionKey(PASSPHRASE, null)
        def saved = Files.readString(passwords())
        start()

        when:
        def response = controller.changeEncryptionKey(OTHER, null)

        then:
        text(response).contains("Enter your current passphrase")
        !encryption.keySet
        Files.readString(passwords()) == saved
    }

    def "a wrong passphrase does not replace a working key"() {
        given:
        controller.setEncryptionKey(PASSPHRASE, null)

        when:
        controller.setEncryptionKey(OTHER, null)
        config.saveAndReloadConfig()

        then:
        encryption.keySet
        password() == "s3cret"
    }

    def "changing the passphrase works when nothing is encrypted yet"() {
        when:
        def response = controller.changeEncryptionKey(PASSPHRASE, null)

        then:
        response.statusCode == HttpStatus.FOUND
        password() == "s3cret"
    }

    def "a short passphrase is refused on #page"() {
        when:
        def response = submit(controller)

        then:
        response.statusCode == HttpStatus.OK
        text(response).contains("at least 12 characters")
        Files.readString(passwords()).contains("s3cret")

        where:
        page          | submit
        "setting it"  | { it.setEncryptionKey("short", null) }
        "changing it" | { it.changeEncryptionKey("short", "/x") }
    }

    def "an unusable salt file is reported on #page"() {
        given:
        Files.createDirectory(docs.resolve("config/encryption.salt"))   // cannot be read as a file

        expect:
        text(submit(controller)).contains(message)

        where:
        page          | message                        | submit
        "setting it"  | "Failed to activate passphrase" | { it.setEncryptionKey(PASSPHRASE, null) }
        "changing it" | "Failed to change passphrase"   | { it.changeEncryptionKey(PASSPHRASE, null) }
    }

    def "shows both forms"() {
        expect:
        controller.encryptionKeyPage(null).body.contains("/config/encryption-key")
        controller.changeEncryptionKeyPage("/x").body.contains("/config/encryption-key/change")
    }

    def "does not redirect to a full address"() {
        expect:
        controller.setEncryptionKey(PASSPHRASE, "https://evil.example").headers.getFirst("Location") == "/config/encryption-key"
    }

    def "does not redirect to another site: #target"() {
        expect:
        controller.setEncryptionKey(PASSPHRASE, target).headers.getFirst("Location") == "/config/encryption-key"

        where:
        target << ["//evil.example", "/\\evil.example", "/\t/evil.example"]
    }
}
