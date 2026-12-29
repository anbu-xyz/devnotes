package uk.anbu.devnotes.service

import org.springframework.web.server.ResponseStatusException
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.SchemaPageService.ColumnNotes
import uk.anbu.devnotes.service.SchemaPageService.TableNotes

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

/** Unusual schema pages and requests. */
class SchemaPageEdgesSpec extends Specification {

    static final String URL = "jdbc:h2:mem:schemaedges;DB_CLOSE_DELAY=-1"

    @Shared
    Connection database = DriverManager.getConnection(URL, "sa", "")

    @TempDir
    Path docs

    def locks = new EditLockService()
    ConfigService config = Stub(ConfigService) {
        getDocsDirectory() >> { docs.toString() }
        getDataSourceConfig("db") >> new ConfigService.DataSourceConfig("db", URL, "sa", "", true)
        getDataSourceConfig("locked") >> new ConfigService.DataSourceConfig("locked", URL, "sa", "ENC(a==)", true)
        getDataSourceConfig("down") >> new ConfigService.DataSourceConfig("down", "jdbc:nothing:x", "sa", "", true)
        getDataSourceConfig(_) >> null
    }
    def service = new SchemaPageService(config, locks)

    def setupSpec() {
        database.createStatement().execute("CREATE TABLE trade (id INT PRIMARY KEY, desk VARCHAR(10))")
    }

    private static int status(Closure action) {
        try {
            action()
        } catch (ResponseStatusException e) {
            return e.statusCode.value()
        }
        return 200
    }

    private void file(String name, String content) {
        Files.createDirectories(docs.resolve("database"))
        Files.writeString(docs.resolve("database/$name"), content)
    }

    private static String front(String sources) {
        "---\ntype: database-schema\n${sources}---\n\n# s\n"
    }

    def "lists only schema pages, even ones with unreadable blocks"() {
        expect:
        service.pages() == []

        when:
        file("other.md", "# not one\n")
        file("notes.txt", "x")
        file("bad.md", front("sources:\n  - db/PUBLIC\n  - nonsense\n") + "\n```database-metadata\n[x\n```\n")

        then:
        service.pages()*.name() == ["bad"]
        service.pages()[0].tables() == []
        status { service.page("bad", null) } == 422
        status { service.page("other", null) } == 404
        status { service.page("gone", null) } == 404
        status { service.page("../x", null) } == 400
        status { service.page(null, null) } == 400
    }

    def "a request is refused: #datasource #schema"() {
        expect:
        status { service.create("s", datasource, schema) } == expected

        where:
        datasource | schema    || expected
        null       | "PUBLIC"  || 400
        "db"       | " "       || 400
        "a/b"      | "PUBLIC"  || 400
        "db"       | "a\tb"    || 400
        "db"       | " PUBLIC" || 400
        "nope"     | "PUBLIC"  || 404
        "db"       | "NOPE"    || 404
        "locked"   | "PUBLIC"  || 423
        "down"     | "PUBLIC"  || 502
    }

    def "sources are picked by datasource, and by schema when there are several"() {
        given:
        file("two.md", front("sources:\n  - db/PUBLIC\n  - db/OTHER\n"))

        expect:
        status { service.diff("two", null, null) } == 400
        status { service.diff("two", "db", null) } == 400
        status { service.diff("two", "nope", null) } == 400
        status { service.diff("two", "db", "PUBLIC") } == 200
    }

    def "a source can only be added to a list of sources"() {
        given:
        file("nolist.md", front("sources: [db/OTHER]\n"))

        expect:
        status { service.addSource("nolist", "db", "PUBLIC") } == 422
    }

    def "syncs a page with no tables yet, then notes and removes what disappeared"() {
        given:
        file("s.md", front("sources:\n  - db/PUBLIC\n").replace("\n", "\r\n"))

        expect:
        !service.sync("s", "db", null).applied().inSync()
        service.sync("s", "db", null).applied().inSync()
        status { service.page("s", "nope") } == 404
        service.page("s", " ").tables().size() == 1
        service.page("s", "trade").tables().size() == 1
        status { service.annotate("s", "nope", new TableNotes(null, null)) } == 404
        status { service.annotate("s", "trade", new TableNotes(null, [nope: null])) } == 400

        when:
        service.annotate("s", "trade", new TableNotes("Trades", [desk: new ColumnNotes("Desk", ["A": "x"]),
                                                                 id  : null]))
        service.annotate("s", "trade", new TableNotes(null, [desk: new ColumnNotes(null, null)]))
        database.createStatement().execute("CREATE TABLE extra (id INT)")
        service.sync("s", "db", "PUBLIC")
        database.createStatement().execute("ALTER TABLE trade DROP COLUMN desk")
        def column = service.sync("s", "db", null)
        database.createStatement().execute("DROP TABLE trade")
        def table = service.sync("s", "db", null)

        then:
        column.removedDescriptions()*.column() == ["desk"]
        table.removedDescriptions()*.column() == [null]
        Files.readString(docs.resolve("database/s.md")).contains("\r\n")

        and: "an empty note takes a description away"
        service.annotate("s", "extra", new TableNotes(" ", [id: new ColumnNotes(" ", [:])]))
                .table.description == null
    }

    def "a page open in the editor is not written"() {
        given:
        locks.tryAcquireLock("database/s.md", "token", false)

        expect:
        status { service.create("s", "db", "PUBLIC") } == 409
    }
}
