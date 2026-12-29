package uk.anbu.devnotes.controller

import com.fasterxml.jackson.databind.ObjectMapper
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.RecentFiles
import uk.anbu.devnotes.service.RecentViews

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Instant

class RecentlyModifiedControllerSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    def views = new RecentViews(config)
    def controller = new RecentlyModifiedController(new RecentFiles(config), views, TestTemplates.ENGINE, new ObjectMapper())

    private void page(String name, long ageSeconds) {
        def file = docs.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, "x")
        Files.setLastModifiedTime(file, FileTime.from(Instant.now().minusSeconds(ageSeconds)))
    }

    def "both columns are empty when there are no pages"() {
        given:
        page("notes.txt", 0)
        page("noextension", 0)

        when:
        def response = controller.locateRecentFiles(false)

        then:
        response.statusCode.value() == 200
        response.body.contains("No pages found")
        response.body.contains("No pages viewed yet")
    }

    def "viewed pages are listed beside the changed ones, even when only one has changed"() {
        given:
        page("only one.md", 5)
        views.record("only one.md")

        when:
        def html = controller.locateRecentFiles(false)
        def json = new ObjectMapper().readValue(controller.locateRecentFiles(true).body, Map)

        then:
        html.statusCode.value() == 200
        html.body.count('href="/markdown?filename=only%20one.md"') == 2
        json.results*.fileName == ["only one.md"]
        json.viewed*.fileName == ["only one.md"]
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

    def "hidden files and folders are left out"() {
        given:
        ["a.md", "b.md", ".hidden.md", ".git/c.md", "sub/.idea/d.md"].each { page(it, 0) }

        expect:
        new ObjectMapper().readValue(controller.locateRecentFiles(true).body, Map).results*.fileName.sort() ==
                ["a.md", "b.md"]
    }

    def "the page shows the last result while it checks, and JSON is always fresh"() {
        given:
        page("old.md", 100)
        controller.locateRecentFiles(true)
        page("new.md", 0)

        when:
        def html = controller.locateRecentFiles(false)

        then: "no redirect to what may no longer be the only match"
        html.statusCode.value() == 200
        html.body.contains("old.md")
        !html.body.contains("new.md")
        html.body.contains("/js/recent.js")

        and:
        controller.locateRecentFiles(true).body.contains("new.md")
        controller.locateRecentFiles(false).body.contains("new.md")
    }

    def "a folder that cannot be read is reported"() {
        given:
        def missing = Stub(ConfigService) { getDocsDirectory() >> { docs.resolve("missing").toString() } }
        def broken = new RecentlyModifiedController(new RecentFiles(missing), views, TestTemplates.ENGINE, new ObjectMapper())

        expect:
        broken.locateRecentFiles(false).statusCode.value() == 500
    }
}
