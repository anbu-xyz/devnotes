package uk.anbu.devnotes.markdown.code

import com.fasterxml.jackson.databind.ObjectMapper
import spock.lang.Specification
import uk.anbu.devnotes.markdown.code.datablock.DataResult
import uk.anbu.devnotes.markdown.code.datablock.QueryParameters

import java.sql.Date
import java.sql.Timestamp

class DataResultSpec extends Specification {

    def "values display the same after being written as JSON and read back: #value"() {
        given:
        def mapper = new ObjectMapper()
        def result = DataResult.of([v: "string"], [[v: value] as LinkedHashMap], false)

        when:
        def read = mapper.readValue(mapper.writeValueAsString(result), DataResult)
        def cell = DataBlockTranslator.cell("v", read.toRows()[0].v, [:])

        then:
        cell == DataBlockTranslator.cell("v", value, [:])

        where:
        value << [7, 9_000_000_000L, new BigDecimal("1234.5000"), 0.1d, 1.0e7d, 2.5f, true, "text", null,
                  Date.valueOf("2026-01-31"), Timestamp.valueOf("2026-01-31 09:30:00"),
                  new DataResult.BlobSize(3)]
    }

    def "a column holding different kinds of value is kept as text"() {
        expect:
        DataResult.of([v: "integer"], [[v: 1] as LinkedHashMap, [v: "two"] as LinkedHashMap], false).toRows()*.v == ["1", "two"]
    }

    def "a value that does not fit its declared type is refused: #value as #type"() {
        when:
        QueryParameters.coerce(value, type)

        then:
        thrown(IllegalArgumentException)

        where:
        value        | type
        "1.5"        | "integer"
        "yes"        | "boolean"
        "31/01/2026" | "date"
        "noon"       | "timestamp"
        "x"          | "decimal"
        ["1", "x"]   | "long"
    }
}
