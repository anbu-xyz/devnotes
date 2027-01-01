package uk.anbu.devnotes

import spock.lang.Specification

import java.nio.file.Files
import java.nio.file.Path

class PageCharsetSpec extends Specification {

    def "every page with a head says it is UTF-8, so browsers do not guess"() {
        given:
        def pages = Files.walk(Path.of("src/main/jte")).withCloseable { paths ->
            paths.filter { it.toString().endsWith(".jte") }.toList()
        }.findAll { Files.readString(it).contains("<head>") }

        expect:
        !pages.isEmpty()
        pages.findAll { !(Files.readString(it) =~ /(?i)<meta\s+charset="utf-8"/) } == []
    }
}
