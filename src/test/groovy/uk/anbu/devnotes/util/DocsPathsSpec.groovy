package uk.anbu.devnotes.util

import spock.lang.Specification

import java.nio.file.Path

class DocsPathsSpec extends Specification {

    Path docs = Path.of("some", "docs")

    def "keeps #parts inside the folder"() {
        expect:
        DocsPaths.resolve(docs, parts as String[]) == (expected ? docs.resolve(expected) : docs)

        where:
        parts                      | expected
        ["a.md"]                   | "a.md"
        ["/a.md"]                  | "a.md"
        ["sub", "a.md"]            | "sub/a.md"
        ["sub/../a.md"]            | "a.md"
        ["."]                      | ""
        [null, "a.md"]             | "a.md"
    }

    def "rejects #parts"() {
        when:
        DocsPaths.resolve(docs, parts as String[])

        then:
        thrown(DocsPaths.OutsideDocsException)

        where:
        parts << [[".."], ["../docs-other/a.md"], ["sub", "../../a.md"]]
    }

    def "does not allow the folder itself to be changed: '#part'"() {
        when:
        DocsPaths.resolveEntry(docs, part)

        then:
        thrown(DocsPaths.OutsideDocsException)

        where:
        part << ["", ".", "/", "sub/.."]
    }
}
