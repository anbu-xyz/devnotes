package uk.anbu.devnotes.markdown.code

import spock.lang.Specification
import uk.anbu.devnotes.markdown.code.datablock.DataResult
import uk.anbu.devnotes.util.JdbcTypeMapper

import javax.sql.rowset.serial.SerialBlob
import javax.sql.rowset.serial.SerialClob
import java.sql.Types

class DataResultShapesSpec extends Specification {

    def "every kind of value survives being saved"() {
        given:
        def row = [s: 1 as short, b: 1 as byte, big: 2G, f: 1.5f, d: 2.5d, flag: true, blob: new SerialBlob([1, 2] as byte[]),
                   size: new DataResult.BlobSize(3), clob: new SerialClob("text".toCharArray()), mixed: 1, none: null]
        def described = row.keySet().collectEntries { [it, "string"] } as LinkedHashMap

        when:
        def rows = DataResult.of(described, [row, [mixed: "x"]], false).toRows()

        then:
        rows[0].s == 1G && rows[0].b == 1G && rows[0].big == 2G
        rows[0].f == 1.5f && rows[0].d == 2.5d && rows[0].flag
        rows[0].blob.toString() == "<blob, 2 bytes>"
        rows[0].size.length() == 3
        rows[0].clob == "text"
        rows[0].mixed == "1"
        rows[0].none == null
        rows[1].s == null
    }

    def "SQL type #sql is #name"() {
        expect:
        DataResult.typeOfSql(sql) == name

        where:
        sql            || name
        Types.TINYINT  || "integer"
        Types.NUMERIC  || "decimal"
        Types.FLOAT    || "double"
        Types.REAL     || "float"
        Types.BIT      || "boolean"
        Types.BLOB     || "blob"
        Types.VARCHAR  || "string"
    }

    def "column types are named for the database and Java: #type"() {
        expect:
        JdbcTypeMapper.formatType("h2", type, size, digits) == formatted
        JdbcTypeMapper.toJavaType(type) != null

        where:
        type                 | size | digits || formatted
        null                 | 0    | 0      || ""
        "SMALLINT UNSIGNED"  | 5    | 0      || "SMALLINT UNSIGNED"
        "MEDIUMINT UNSIGNED" | 5    | 0      || "MEDIUMINT UNSIGNED"
        "BIGINT UNSIGNED"    | 5    | 0      || "BIGINT UNSIGNED"
        "INTEGER UNSIGNED"   | 5    | 0      || "INTEGER UNSIGNED"
        "TINYINT UNSIGNED"   | 3    | 0      || "TINYINT UNSIGNED"
        "BOOLEAN ARRAY"      | 1    | 0      || "BOOLEAN ARRAY"
        "BOOL ARRAY"         | 1    | 0      || "BOOL ARRAY"
        "BIT VARYING"        | 1    | 0      || "BIT VARYING"
        "DECIMAL"            | 10   | 2      || "DECIMAL(10,2)"
        "CLOB"               | 0    | 0      || "CLOB"
        "REAL"               | 4    | 0      || "REAL(4)"
        "DOUBLE"             | 8    | 0      || "DOUBLE(8)"
        "MEDIUMINT"          | 8    | 0      || "MEDIUMINT"
    }

    def "a missing product or type has a default"() {
        expect:
        JdbcTypeMapper.resolveTypeFieldName(null) == "db-type"
        JdbcTypeMapper.resolveTypeFieldName("Oracle") == "oracle-type"
        JdbcTypeMapper.toJavaType(null) == "java.lang.Object"
    }
}
