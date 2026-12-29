package uk.anbu.devnotes.markdown.code.datablock

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import spock.lang.Specification

import java.sql.Timestamp
import java.sql.Types

class QueryParametersSpec extends Specification {

    private static YamlCodeblockConfig config(String yaml) {
        new ObjectMapper(new YAMLFactory()).readValue(yaml, YamlCodeblockConfig)
    }

    def "a value is converted to #type"() {
        expect:
        QueryParameters.coerce(value, type) == expected

        where:
        value                 | type        | expected
        "7"                   | " Integer " | 7
        "7"                   | "bigint"    | 7L
        "1.5"                 | "real"      | 1.5d
        "TRUE"                | "bool"      | true
        "false"               | "boolean"   | false
        7                     | "text"      | "7"
        "2026-01-31"          | "datetime"  | Timestamp.valueOf("2026-01-31 00:00:00")
        "2026-01-31T10:15:00" | "timestamp" | Timestamp.valueOf("2026-01-31 10:15:00")
        ["1", "2"]            | "int"       | [1, 2]
        null                  | "int"       | null
        "x"                   | null        | "x"
        "x"                   | " "         | "x"
        "x"                   | "unheard"   | "x"
    }

    def "#value is not a #type"() {
        when:
        QueryParameters.coerce(value, type)

        then:
        thrown(IllegalArgumentException)

        where:
        value        | type
        "yes"        | "boolean"
        "1.5"        | "int"
        "abc"        | "double"
        "31/01/2026" | "date"
    }

    def "values that do not fit their type, or have none, are bound as written"() {
        given:
        def block = config('''
parameters:
  id: {value: abc, type: int}
  note: {type: string}
  plain: 5
  data: {value: x, type: blob}
  odd: {value: x, type: unheard}
  untyped: {value: x, type: ' '}
  skipped:
''')

        when:
        def source = QueryParameters.source(block, [__exchangeRatesVersion: 1L])

        then:
        source.getValue("id") == "abc"
        source.getSqlType("id") == Types.INTEGER
        source.getValue("note") == null
        source.getValue("plain") == 5
        source.getSqlType("data") == Types.BLOB
        !source.hasValue("__exchangeRatesVersion")
        QueryParameters.declaredType(block, "absent") == null
    }

    def "a block with no parameters has only the shared values"() {
        given:
        def block = config("parameters:")

        expect:
        QueryParameters.values(block, [a: 1]) == [a: 1]
        QueryParameters.declaredType(block, "a") == null
    }
}
