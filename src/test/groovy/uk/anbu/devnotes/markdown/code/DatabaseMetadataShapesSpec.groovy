package uk.anbu.devnotes.markdown.code

import org.commonmark.node.FencedCodeBlock
import spock.lang.Specification
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaDiff

/** Metadata blocks with parts missing, and views and keys over several columns. */
class DatabaseMetadataShapesSpec extends Specification {

    def translator = new DatabaseMetadataBlockTranslator()

    private static FencedCodeBlock block(String literal) {
        def block = new FencedCodeBlock()
        block.info = "database-metadata"
        block.literal = literal
        block
    }

    static final String VIEW = '''
table: {name: v, type: view, datasource: db}
columns:
  a: {db-type: int, nullable: false, default: "1", values: {x: y}}
  b: {db-type: int}
primary-key: [a, b]
foreign-keys:
  - {name: f, columns: [a, b], references: {schema: s, table: t, columns: [c, d]}}
indexes:
  - {name: i, columns: [b], unique: true}
'''

    def "renders what is there: #yaml"() {
        expect:
        translator.markdown(block(yaml)).get().contains(expected)
        translator.html(block(yaml)) != null

        where:
        yaml                                         || expected
        VIEW                                         || "(view)"
        "columns: {a: {db-type: int}}"               || "(unnamed)"
        "table: {description: d}\ncolumns: {a: {}}"  || "(unnamed)"
        "table: {name: t, datasource: ' '}"          || "**t**"
    }

    def "an unreadable block is left alone"() {
        expect:
        translator.markdown(block("[x")).empty
    }

    def "types from another database and new descriptions survive a merge"() {
        given:
        def page = table([a: column(oracleType: "number", javaType: "java.lang.Long")])
        def live = table([a: column(h2Type: "int", javaType: "java.lang.Integer"), b: column(dbType: "int")])

        when:
        def merged = SchemaDiff.merge(page, live)

        then:
        merged.columns.a.oracleType == "number"
        merged.columns.a.h2Type == "int"
        merged.columns.a.javaType == "java.lang.Long"
        merged.columns.b.dbType == "int"
        SchemaDiff.compare(page, live).addedColumns() == ["b"]
        SchemaDiff.compare(live, page).removedColumns() == ["b"]

        and: "a changed type takes the live Java type"
        SchemaDiff.merge(table([a: column(h2Type: "bigint", javaType: "x")]), live).columns.a.javaType ==
                "java.lang.Integer"
    }

    private static DatabaseMetadataConfig table(Map columns) {
        def config = new DatabaseMetadataConfig()
        config.table = new DatabaseMetadataConfig.TableInfo(name: "t")
        config.columns = columns
        config
    }

    private static DatabaseMetadataConfig.ColumnConfig column(Map values) {
        new DatabaseMetadataConfig.ColumnConfig(values)
    }
}
