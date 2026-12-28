package uk.anbu.devnotes.markdown.code

import spock.lang.Specification
import uk.anbu.devnotes.markdown.code.datablock.SelectQuery

class SelectQuerySpec extends Specification {

    def "a single select is accepted, without its closing semicolon"() {
        expect:
        SelectQuery.check(query) == checked

        where:
        query                                      || checked
        "  select 1;  "                            || "select 1"
        "-- it's fine\nSELECT ';' AS \"a;b\""      || "-- it's fine\nSELECT ';' AS \"a;b\""
        "/* drop */ (SELECT 1) UNION (SELECT 2)"   || "/* drop */ (SELECT 1) UNION (SELECT 2)"
        "WITH a AS (SELECT 1) SELECT * FROM a"     || "WITH a AS (SELECT 1) SELECT * FROM a"
        "SELECT 'it''s -- not a comment' FROM t"   || "SELECT 'it''s -- not a comment' FROM t"
    }

    def "anything else is refused"() {
        when:
        SelectQuery.check(query)

        then:
        thrown(IllegalArgumentException)

        where:
        query << [null, "", "DELETE FROM t", "DROP TABLE t", "selection", "SELECT 1; DROP TABLE t",
                  "SELECT '--'; DROP TABLE t", "-- select\nUPDATE t SET a = 1", "SELECT 'unclosed",
                  "SELECT 1 /* unclosed"]
    }
}
