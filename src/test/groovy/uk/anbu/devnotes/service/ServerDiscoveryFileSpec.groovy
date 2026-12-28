package uk.anbu.devnotes.service

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.mock.env.MockEnvironment
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class ServerDiscoveryFileSpec extends Specification {

    @TempDir
    Path temp

    ConfigService config = Stub(ConfigService) {
        getDocsDirectory() >> { temp.resolve("docs").toString() }
    }

    private ServerDiscoveryFile discovery(Map properties) {
        def environment = new MockEnvironment().withProperty("devnotes.discoveryDirectory", temp.toString())
        properties.each { name, value -> environment.setProperty(name, value) }
        new ServerDiscoveryFile(environment, config)
    }

    private Map written(int port = 8443) {
        new ObjectMapper().readValue(temp.resolve("${port}.json").toFile(), Map)
    }

    def "says where a TLS server is and which certificate to trust, until it stops"() {
        given:
        def certificate = Files.writeString(temp.resolve("local.crt"), "x")
        def discovery = discovery("server.ssl.enabled": "true", "server.ssl.bundle": "local",
                "server.address": "127.0.0.1",
                "spring.ssl.bundle.pem.local.keystore.certificate": "file:" + certificate)

        when:
        discovery.write(8443)

        then:
        def docs = temp.resolve("docs").toString()
        with(written()) {
            url == "https://localhost:8443"
            port == 8443
            it.certificate == certificate.toString()
            docsDirectory == docs
            pid == ProcessHandle.current().pid()
        }

        when:
        discovery.delete()

        then:
        !Files.exists(temp.resolve("8443.json"))
    }

    def "gives no certificate when there is no file to point at: #location"() {
        given:
        def discovery = discovery("server.ssl.certificate": location)

        when:
        discovery.write(9000)

        then:
        written(9000).url == "https://localhost:9000"
        !written(9000).containsKey("certificate")

        where:
        location << ["classpath:server.crt", "-----BEGIN CERTIFICATE-----", "no/such/file.crt"]
    }

    def "a server listening on #address is reached at #url"() {
        when:
        discovery("server.address": address).write(8080)

        then:
        written(8080).url == url

        where:
        address     || url
        ""          || "http://localhost:8080"
        "0.0.0.0"   || "http://localhost:8080"
        "192.0.2.5" || "http://192.0.2.5:8080"
    }

    def "a blank directory turns it off, and nothing is deleted"() {
        given:
        def discovery = discovery("devnotes.discoveryDirectory": " ")

        when:
        discovery.write(8443)
        discovery.delete()

        then:
        !Files.exists(temp.resolve("8443.json"))
    }

    def "a directory that cannot be written does not stop the application"() {
        given:
        def file = Files.writeString(temp.resolve("taken"), "x")

        when:
        discovery("devnotes.discoveryDirectory": file.toString()).write(8443)

        then:
        noExceptionThrown()
    }
}
