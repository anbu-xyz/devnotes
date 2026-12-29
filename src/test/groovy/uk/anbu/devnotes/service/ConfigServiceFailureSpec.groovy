package uk.anbu.devnotes.service

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/** Settings files that cannot be read or written, and optional settings. */
class ConfigServiceFailureSpec extends Specification {

    @TempDir
    Path docs

    private ConfigServiceImpl service(EncryptionService encryption = null) {
        def config = new ConfigServiceImpl(encryption)
        config.docsDirectory = docs.toString()
        config
    }

    private void write(String name, String content) {
        Files.createDirectories(docs.resolve("config"))
        Files.writeString(docs.resolve("config/$name"), content)
    }

    def "a broken #file is reported"() {
        given:
        write(file, "[not: valid")

        when:
        service().init()

        then:
        thrown(RuntimeException)

        where:
        file << ["datasource.yaml", "config.yaml"]
    }

    def "a setting that cannot be saved is reported"() {
        given: "a folder where the file belongs"
        Files.createDirectories(docs.resolve("config/$file"))

        when:
        service().saveAndReloadConfig()

        then:
        thrown(RuntimeException)

        where:
        file << ["datasource.yaml", "config.yaml"]
    }

    def "without encryption passwords are stored and read as they are"() {
        given:
        write("datasource.yaml", "a:\n  url: u\n  username: n\n  password: ENC(x==)\n")
        def config = service()
        config.init()

        expect:
        !config.encryptionKeySet
        config.getDataSourceConfig("a").password() == "ENC(x==)"

        when:
        config.updateDataSources(["datasources[a].password": "********", "datasources[a].other": "1",
                                  "datasources[a].username": "m", "datasources[b].url": "v", "datasourcesX.url": "w",
                                  "unrelated": "y", "other[a].url": "z"])
        config.saveAndReloadConfig()

        then:
        config.getDataSourceConfig("a").username() == "m"
        config.getDataSourceConfig("b").url() == "v"
    }

    def "optional paths are empty until set, and the docs folder has a default"() {
        given:
        def config = new ConfigServiceImpl(new EncryptionService())

        expect:
        config.getSshKey().empty
        config.getChromeDriverLocation().empty

        when:
        config.sshKeyFile = " "
        config.chromeDriverLocation = " "

        then:
        config.getSshKey().empty
        config.getChromeDriverLocation().empty

        when:
        config.sshKeyFile = "key"
        config.chromeDriverLocation = "driver"

        then:
        config.getSshKey().get() == "key"
        config.getChromeDriverLocation().get() == "driver"

        when:
        def blank = new ConfigServiceImpl(null)
        blank.docsDirectory = ""
        blank.init()

        then:
        blank.docsDirectory.endsWith("docs" + File.separator)
    }
}
