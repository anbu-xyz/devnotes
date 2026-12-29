package uk.anbu.devnotes.service

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class RecentViewsSpec extends Specification {

    @TempDir
    Path docs

    Path base
    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { (base ?: docs).toString() } }
    def views = new RecentViews(config)

    def cleanup() {
        views.close()
    }

    private void view(String... names) {
        names.each {
            Files.writeString(docs.resolve(it), "x")
            views.record(it)
        }
    }

    private Path saved() {
        docs.resolve("config/recently-viewed.yaml")
    }

    def "each page is listed once, the latest view first"() {
        when:
        view("a.md", "b.md", "a.md")

        then:
        views.list()*.fileName() == ["a.md", "b.md"]
        views.list().every { it.howLongAgo() }

        and: "it survives a restart, and stays out of git"
        new RecentViews(config).list()*.fileName() == ["a.md", "b.md"]
        Files.readString(docs.resolve("config/.gitignore")) == "recently-viewed.yaml\n"
    }

    def "shows twenty, making up for pages that have gone"() {
        when:
        view((1..45).collect { "p${it}.md".toString() } as String[])
        views.list()
        Files.delete(docs.resolve("p45.md"))

        then:
        views.list().size() == 20
        views.list().first().fileName() == "p44.md"
        Files.readString(saved()).count("path:") == 40
    }

    def "a damaged list is started again: #content"() {
        given:
        Files.createDirectories(saved().parent)
        Files.writeString(saved(), content)
        Files.writeString(docs.resolve("a.md"), "x")

        expect:
        views.list()*.fileName() == listed

        when:
        view("b.md")

        then:
        views.list()*.fileName() == ["b.md"] + listed

        where:
        content                                  || listed
        "[not valid"                             || []
        "- null\n- {viewedAt: x}\n"              || []
        "- {path: a.md}\n"                       || ["a.md"]
        "- {path: a.md, viewedAt: yesterday}\n"  || ["a.md"]
    }

    def "a view that cannot be saved is only logged"() {
        given:
        base = Files.writeString(docs.resolve("a-file"), "x")

        when:
        views.record("a.md")

        then:
        views.list() == []
    }
}
