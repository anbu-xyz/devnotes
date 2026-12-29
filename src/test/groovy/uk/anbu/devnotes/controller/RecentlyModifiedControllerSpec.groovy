package uk.anbu.devnotes.controller

import com.fasterxml.jackson.databind.ObjectMapper
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.service.ConfigService

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant

class RecentlyModifiedControllerSpec extends Specification {

    @TempDir
    Path docs

    def controller = new RecentlyModifiedController(
            Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } },
            TestTemplates.ENGINE, new ObjectMapper())

    private void page(String name, long ageSeconds) {
        def file = docs.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, "x")
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minusSeconds(ageSeconds)))
    }

    def "there is nothing to show in an empty folder"() {
        given:
        page("notes.txt", 0)
        page("noextension", 0)

        expect:
        controller.locateRecentFiles(false).statusCode.value() == 404
    }

    def "the only page is opened straight away"() {
        given:
        page("only.md", 5)

        when:
        def response = controller.locateRecentFiles(false)

        then:
        response.statusCode.value() == 302
        response.headers.getFirst("Location") == "/markdown?filename=only.md"
    }

    def "lists the twenty most recently changed pages, newest first"() {
        given:
        // written oldest first and newest first, so that pages both enter and leave the list
        (1..25).each { page("a/p${it}.md", it * 100) }

        when:
        def json = new ObjectMapper().readValue(controller.locateRecentFiles(true).body, Map)
        def html = controller.locateRecentFiles(false)

        then:
        json.results.size() == 20
        json.results.first().fileName == "a/p1.md"
        !json.results*.fileName.contains("a/p21.md")
        html.statusCode.value() == 200
        html.body.contains("a/p1.md")
    }

    def "a folder that cannot be read is reported"() {
        given:
        def broken = new RecentlyModifiedController(
                Stub(ConfigService) { getDocsDirectory() >> { docs.resolve("missing").toString() } },
                TestTemplates.ENGINE, new ObjectMapper())

        expect:
        broken.locateRecentFiles(false).statusCode.value() == 500
    }
}
