package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.jsoup.Jsoup
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaDiff
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.ConfigServiceImpl

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.sql.Connection
import java.sql.DriverManager

/** Checking a block against another datasource of the same type, such as the UAT copy of a dev database. */
class DatabaseMetadataTargetsSpec extends Specification {

    static final String DEV = "jdbc:h2:mem:targetsdev;DB_CLOSE_DELAY=-1"
    static final String UAT = "jdbc:h2:mem:targetsuat;DB_CLOSE_DELAY=-1"

    @Shared
    Connection dev
    @Shared
    Connection uat

    def setupSpec() {
        dev = DriverManager.getConnection(DEV, "sa", "")
        uat = DriverManager.getConnection(UAT, "sa", "")
        dev.createStatement().execute('CREATE SCHEMA "inst-01-dev"')
        dev.createStatement().execute(
                'CREATE TABLE "inst-01-dev".instrument (id INT PRIMARY KEY, name VARCHAR(200), venue VARCHAR(10))')
        uat.createStatement().execute('CREATE SCHEMA "inst-03-uat"')
        uat.createStatement().execute(
                'CREATE TABLE "inst-03-uat".instrument (id INT PRIMARY KEY, name VARCHAR(100) NOT NULL, extra INT)')
    }

    def cleanupSpec() {
        dev?.close()
        uat?.close()
    }

    static final String BLOCK = '''
table:
  name: instrument
  datasource: inst-dev
  schema: inst-01-dev
primary-key: [id]
columns:
  id:
    h2-type: INTEGER
    nullable: false
  name:
    h2-type: CHARACTER VARYING(200)
  venue:
    h2-type: CHARACTER VARYING(10)
indexes: []
'''

    private static ConfigService.DataSourceConfig source(String name, String url, String type, String schema) {
        new ConfigService.DataSourceConfig(name, url, "sa", "", false, type, schema)
    }

    private DatabaseMetadataController controller() {
        def sources = [
                "inst-uat": source("inst-uat", UAT, "Instrument", "inst-03-uat"),
                "inst-dev": source("inst-dev", DEV, "instrument", "inst-01-dev"),
                "trades"  : source("trades", DEV, "trade", null),
                "plain"   : source("plain", DEV, null, null)]
        def config = Stub(ConfigService) {
            getDataSourceConfig(_) >> { String name -> sources[name] }
            getDataSources() >> sources
        }
        def engine = TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")),
                Paths.get("src/main/jte"), ContentType.Html)
        new DatabaseMetadataController(config, engine)
    }

    def "a datasource can be compared with the others of its type"() {
        when:
        def choices = controller().targets(["inst-dev", "trades", "plain", "gone", "plain"])

        then:
        choices*.datasource() == ["inst-dev", "trades", "plain", "gone"]
        choices[0].targets()*.name() == ["inst-dev", "inst-uat"]
        choices[0].targets()*.schema() == ["inst-01-dev", "inst-03-uat"]
        choices[1].targets()*.name() == ["trades"]
        choices[2].targets()*.name() == ["plain"]
        choices[3].targets()*.name() == ["gone"]
    }

    def "with several datasources of the type the check first asks which"() {
        when:
        def doc = Jsoup.parse(controller().check("inst-dev", BLOCK, null))

        then:
        doc.select("button[name=target]")*.attr("value") == ["inst-dev", "inst-uat"]
        doc.select("button[name=target]")*.text() == ["inst-dev (inst-01-dev)", "inst-uat (inst-03-uat)"]
        doc.selectFirst("input[name=datasource]").val() == "inst-dev"
        doc.select("[data-status]").isEmpty()
    }

    def "the chosen datasource is compared in its own schema"() {
        when:
        def doc = Jsoup.parse(controller().check("inst-dev", BLOCK, "inst-dev"))

        then:
        doc.selectFirst("[data-status]").attr("data-status") == "match"
        doc.select(".db-meta-diff-title").text().contains("datasource 'inst-dev', schema 'inst-01-dev'")
        doc.select(".db-meta-diff-match").text().contains("3 column(s) match")
    }

    def "differences in types, nullability and columns are reported"() {
        when:
        def doc = Jsoup.parse(controller().check("inst-dev", BLOCK, "inst-uat"))
        def changes = doc.select(".db-meta-diff-changed li")*.text()

        then:
        doc.selectFirst("[data-status]").attr("data-status") == "differ"
        changes.contains("name, h2-type: page CHARACTER VARYING(200), database CHARACTER VARYING(100)")
        changes.contains("name, nullable: page true, database false")
        doc.select(".db-meta-diff-match").text().contains("1 column(s) match")
        doc.select(".db-meta-diff-undocumented li").text().contains("extra")
        doc.select(".db-meta-diff-ghost li").text() == "venue"
    }

    def "differences in keys, indexes and table or view are reported"() {
        given:
        def block = BLOCK.replace("primary-key: [id]", "primary-key: [name]")
                .replace("  schema: inst-01-dev\n", "  schema: inst-01-dev\n  type: view\n")
                .replace("indexes: []", "indexes:\n- columns: [venue]")

        when:
        def changes = Jsoup.parse(controller().check("inst-dev", block, "inst-dev"))
                .select(".db-meta-diff-changed li")*.text()

        then:
        ["table, type:", "table, primary-key:", "table, indexes:"].every { start ->
            changes.any { it.startsWith(start) }
        }
    }

    def "a type written as #page is #verdict #live in the database"() {
        when:
        def changes = SchemaDiff.compare(table(page), table(live)).changes()

        then:
        changes.isEmpty() == (verdict == "the same as")

        where:
        page            | live                       | verdict
        "varchar(200)"  | "CHARACTER VARYING(200)"   | "the same as"
        "int"           | "INTEGER"                  | "the same as"
        "timestamp"     | "TIMESTAMP(26,6)"          | "the same as"
        "date"          | "DATE(7)"                  | "the same as"
        "decimal(10,2)" | "NUMERIC(10,2)"            | "the same as"
        "varchar(20)"   | "CHARACTER VARYING(200)"   | "not"
        "varchar2(20)"  | "CHAR(20)"                 | "not"
        "number(10)"    | "NUMBER"                   | "not"
    }

    private static DatabaseMetadataConfig table(String type) {
        new DatabaseMetadataConfig(table: new DatabaseMetadataConfig.TableInfo(name: "t"),
                columns: [c: new DatabaseMetadataConfig.ColumnConfig(h2Type: type)])
    }

    def "a datasource of another type is refused"() {
        expect:
        controller().check("inst-dev", BLOCK, "trades").contains("not a datasource of the same type")
    }

    def "a datasource without a type is checked straight away, in the block's schema"() {
        when:
        def doc = Jsoup.parse(controller().check("plain", BLOCK.replace("inst-dev", "plain"), null))

        then:
        doc.select(".db-meta-diff-title").text().contains("datasource 'plain', schema 'inst-01-dev'")
    }

    @TempDir
    Path docs

    def "type and schema are saved from the config page and read back"() {
        given:
        Files.createDirectories(docs.resolve("config"))
        Files.writeString(docs.resolve("config/datasource.yaml"),
                "db:\n  url: \"jdbc:h2:mem:x\"\n  username: sa\n  password: \"\"\n")
        def config = new ConfigServiceImpl(null)
        config.docsDirectory = docs.toString()
        config.init()

        when:
        config.updateDataSources(["datasources[db].type": " instrument ", "datasources[db].schema": "inst-01-dev"])
        config.saveAndReloadConfig()

        then:
        config.getDataSourceConfig("db").type() == "instrument"
        config.getDataSourceConfig("db").schema() == "inst-01-dev"

        when: "the fields are emptied"
        config.updateDataSources(["datasources[db].type": "", "datasources[db].schema": ""])
        config.saveAndReloadConfig()

        then: "the file is as an older build expects it"
        config.getDataSourceConfig("db").type() == null
        !Files.readString(docs.resolve("config/datasource.yaml")).contains("type")
        !Files.readString(docs.resolve("config/datasource.yaml")).contains("schema")
    }
}
