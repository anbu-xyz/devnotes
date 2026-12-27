package uk.anbu.devnotes.module

import spock.lang.IgnoreIf
import spock.lang.Specification
import spock.lang.TempDir

@IgnoreIf({ !RipgrepSearch.findOnPath().present })
class RipgrepSearchSpec extends Specification {
    @TempDir
    File tempDir

    SearchExecutor executor

    def setup() {
        executor = new SearchExecutor(tempDir.absolutePath, RipgrepSearch.findOnPath())
    }

    private void write(String name, String content) {
        def file = new File(tempDir, name)
        file.parentFile.mkdirs()
        file.setText(content, "UTF-8")
    }

    def "returns line numbers and highlighted segments, also after multi-byte characters"() {
        given:
        write("a.md", "first\r\ncafé — Target here\r\n")

        when:
        def match = executor.search("", "target", false).results()[0].matches()[0]

        then:
        match.lineNumber() == 2
        match.segments()*.text() == ["café — ", "Target", " here"]
        match.segments()*.highlighted() == [false, true, false]
    }

    def "requires every word to be present, on any line"() {
        given:
        write("both.md", "alpha\nbeta")
        write("one.md", "alpha only")
        write("overlap.md", "testing")

        expect:
        executor.search("", "alpha beta", false).results()*.fileName() == ["both.md"]
        executor.search("", "test testing", false).results()*.fileName() == ["overlap.md"]
    }

    def "searches ignored and hidden markdown files but no other file types"() {
        given:
        write(".gitignore", "ignored.md")
        write("ignored.md", "needle")
        write(".hidden/note.md", "needle")
        write("other.txt", "needle")

        expect:
        executor.search("", "needle", false).results()*.fileName() == [".hidden/note.md", "ignored.md"]
    }

    def "limits the lines shown per file and clips long lines"() {
        given:
        write("many.md", "hit\n" * 8)
        write("long.md", "x" * 500 + "needle" + "y" * 500)

        when:
        def many = executor.search("", "hit", false).results()[0]
        def clipped = executor.search("", "needle", false).results()[0].preview()

        then:
        many.matches().size() == 5
        many.hiddenMatches() == 3
        clipped.length() < 250
    }

    def "falls back to the built-in search for Java-only regex syntax"() {
        given:
        write("a.md", "foobar")

        when:
        def results = executor.search("", "foo(?=bar)", false, true).results()

        then:
        results*.fileName() == ["a.md"]
        results[0].matches().isEmpty()
    }

    def "treats a query starting with a dash as text"() {
        given:
        write("a.md", "run with --help")

        expect:
        executor.search("", "--help", false).results()*.fileName() == ["a.md"]
    }
}
