package uk.anbu.devnotes.service

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor

class RecentFilesSpec extends Specification {

    @TempDir
    Path docs

    /** Holds each scan until the test lets it run. */
    List<Runnable> waiting = []
    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    def files = new RecentFiles(config, { waiting << it } as Executor)

    def "callers share the running scan, and the next one starts afresh"() {
        given:
        Files.writeString(docs.resolve("a.md"), "x")

        when:
        files.warmUp()
        files.warmUp()

        then:
        waiting.size() == 1
        files.last().empty

        when:
        waiting.remove(0).run()

        then:
        files.last().get().results()*.fileName() == ["a.md"]

        when:
        files.warmUp()

        then:
        waiting.size() == 1
    }

    def "a scan that fails at startup is only logged, and keeps no result"() {
        given:
        def missing = Stub(ConfigService) { getDocsDirectory() >> { docs.resolve("gone").toString() } }
        def failing = new RecentFiles(missing, { it.run() } as Executor)

        when:
        failing.warmUp()

        then:
        noExceptionThrown()
        failing.last().empty
    }
}
