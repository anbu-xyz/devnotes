package uk.anbu.devnotes.markdown.code

import spock.lang.Specification
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaReader

import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet

/** A database such as MySQL, where catalogs take the place of schemas. No driver here behaves so. */
class SchemaReaderCatalogSpec extends Specification {

    private ResultSet rows(List<Map> data) {
        def at = -1
        Stub(ResultSet) {
            next() >> { ++at < data.size() }
            getString(_ as String) >> { String name -> data[at][name] }
            getInt(_ as String) >> { String name -> (data[at][name] ?: 0) as int }
            getShort(_ as String) >> { String name -> (data[at][name] ?: 0) as short }
            getBoolean(_ as String) >> { String name -> data[at][name] as boolean }
        }
    }

    def "reads tables, keys and indexes by catalog"() {
        given:
        DatabaseMetaData meta = Stub(DatabaseMetaData) {
            supportsSchemasInTableDefinitions() >> false
            getDatabaseProductName() >> "MySQL"
            getSearchStringEscape() >> ""
            getCatalogs() >> { rows([[TABLE_CAT: "shop"]]) }
            getTables(_, _, _, _) >> {
                rows([[TABLE_CAT: "shop", TABLE_NAME: "item", TABLE_TYPE: "TABLE", REMARKS: " "],
                      [TABLE_CAT: null, TABLE_NAME: "loose", TABLE_TYPE: "VIEW", REMARKS: "NULL"]])
            }
            getColumns(_, _, _, _) >> {
                rows([[COLUMN_NAME: "ID", TYPE_NAME: "INT", NULLABLE: 0, COLUMN_DEF: "shop.seq"]])
            }
            getPrimaryKeys(_, _, _) >> { rows([[KEY_SEQ: 1, COLUMN_NAME: "ID"]]) }
            getImportedKeys(_, _, _) >> {
                rows([[PKTABLE_CAT: "other", PKTABLE_NAME: "A", FKCOLUMN_NAME: "ID", PKCOLUMN_NAME: "ID"],
                      [PKTABLE_CAT: null, PKTABLE_NAME: "B", FK_NAME: "fk_b", FKCOLUMN_NAME: "ID",
                       PKCOLUMN_NAME: "ID"]])
            }
            getIndexInfo(_, _, _, _, _) >> {
                rows([[TYPE: 0], [TYPE: 3, INDEX_NAME: null], [TYPE: 3, INDEX_NAME: "x", COLUMN_NAME: null],
                      [TYPE: 3, INDEX_NAME: "u", COLUMN_NAME: "ID", ORDINAL_POSITION: 1, NON_UNIQUE: false],
                      [TYPE: 3, INDEX_NAME: "n", COLUMN_NAME: "ID", ORDINAL_POSITION: 1, NON_UNIQUE: true]])
            }
        }
        def connection = Stub(Connection) { getMetaData() >> meta }

        when:
        def schemas = SchemaReader.schemas(connection)
        def tables = SchemaReader.read(connection, "db", "shop", " ")

        then:
        schemas == ["shop"]
        def item = tables.find { it.table.name == "item" }
        item.columns.id.dbType == "INT"
        item.columns.id.defaultValue == "seq"
        item.primaryKey == ["id"]
        item.foreignKeys*.references*.schema.toSet() == ["other", null].toSet()
        item.indexes*.name == ["n"]
    }
}
