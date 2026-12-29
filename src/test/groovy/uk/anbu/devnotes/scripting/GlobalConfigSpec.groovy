package uk.anbu.devnotes.scripting

import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HtmlBlock
import org.quartz.JobDataMap
import org.quartz.JobDetail
import org.quartz.JobExecutionContext
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.controller.GroovyController
import uk.anbu.devnotes.controller.GroovyFileExecuteController
import uk.anbu.devnotes.module.GroovyRenderer
import uk.anbu.devnotes.module.MarkdownRenderer
import uk.anbu.devnotes.markdown.code.DatabaseMetadataBlockTranslator
import uk.anbu.devnotes.scheduled.GroovyScriptJob
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.ScriptSchedulerService
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager

class GlobalConfigSpec extends Specification {

    static final String URL = "jdbc:h2:mem:globalconfig;DB_CLOSE_DELAY=-1"
    static final String COUNT = "globalConfig.withSql('ro') { it.firstRow('select count(*) c from trades').c }"

    @Shared
    Connection database = DriverManager.getConnection(URL, "sa", "")

    @TempDir
    Path docs

    boolean keySet = false
    Map<String, ConfigService.DataSourceConfig> sources = [
            ro    : new ConfigService.DataSourceConfig("ro", URL, "sa", "", true),
            rw    : new ConfigService.DataSourceConfig("rw", URL, "sa", "", false),
            locked: new ConfigService.DataSourceConfig("locked", URL, "sa", "ENC(a==)", true)]

    ConfigService config = Stub(ConfigService) {
        getDocsDirectory() >> { docs.toString() }
        getSqlMaxRows() >> 7
        getChromeDriverLocation() >> Optional.empty()
        getDataSources() >> { sources }
        getDataSourceConfig(_) >> { String name -> sources[name] }
        isEncryptionKeySet() >> { keySet }
    }
    ScriptEnvironment scripts = new ScriptEnvironment(config)

    def setupSpec() {
        database.createStatement().execute("CREATE TABLE trades (id INT)")
        database.createStatement().execute("INSERT INTO trades VALUES (1)")
    }

    def cleanup() {
        database.createStatement().execute("DELETE FROM trades WHERE id > 1")
    }

    def "a script can read the settings"() {
        expect:
        scripts.evaluate("globalConfig.docsDirectory") == docs.toString()
        scripts.evaluate("globalConfig.sqlMaxRows") == "7"
        scripts.evaluate("globalConfig.chromeDriverLocation") == ""
        scripts.evaluate("globalConfig.datasourceNames.join(',')") == "locked,ro,rw"
        scripts.evaluate("def d = globalConfig.datasource('rw'); [d.name, d.username, d.readOnly].join(' ')") ==
                "rw sa false"

        and: "also from a method in the script"
        scripts.evaluate("def docs() { globalConfig.docsDirectory }\ndocs()") == docs.toString()
    }

    def "no password is handed out, even from the URL #url"() {
        given:
        sources.x = new ConfigService.DataSourceConfig("x", url, "u", "s3cret")

        expect:
        scripts.evaluate("globalConfig.datasource('x').url") == shown
        scripts.evaluate("globalConfig.datasource('x').toString()").contains("s3cret") == false
        scripts.evaluate("globalConfig.datasource('x').properties.containsKey('password')") == "false"

        where:
        url                                                  || shown
        "jdbc:h2:mem:a"                                      || "jdbc:h2:mem:a"
        "jdbc:postgresql://h/db?user=u&password=s3cret&a=1"  || "jdbc:postgresql://h/db?user=u&password=***&a=1"
        "jdbc:sqlserver://h;Pwd=s3cret;b=2"                  || "jdbc:sqlserver://h;Pwd=***;b=2"
        "jdbc:oracle:thin:scott/s3cret@//h:1521/x"           || "jdbc:oracle:thin:scott/***@//h:1521/x"
        "jdbc:mysql://scott:s3cret@h/db"                     || "jdbc:mysql://scott:***@h/db"
    }

    def "a query runs over plain JDBC or groovy Sql, and the connection is closed"() {
        expect:
        scripts.evaluate(COUNT) == "1"
        scripts.evaluate("""
            def kept
            globalConfig.withConnection('ro') { connection -> kept = connection }
            kept.isClosed()
        """) == "true"
    }

    def "a read-write datasource keeps changes"() {
        when:
        scripts.evaluate("globalConfig.withSql('rw') { it.execute('insert into trades values (2)') }")

        then:
        scripts.evaluate(COUNT) == "2"
    }

    def "a read-only datasource keeps none, and cannot be overridden by #call"() {
        when:
        scripts.evaluate("globalConfig.withSql('ro') { it.execute('insert into trades values (3)') }")

        then:
        scripts.evaluate(COUNT) == "1"

        when:
        scripts.evaluate("globalConfig.withConnection('ro') { it.${call} }")

        then:
        def e = thrown(Exception)
        e.message.contains("read only") || e.cause.message.contains("read only")

        where:
        call << ["commit()", "setAutoCommit(true)", "setReadOnly(false)"]
    }

    def "asking more of a read-only connection is allowed, and its errors are passed on"() {
        when:
        scripts.evaluate("globalConfig.withConnection('ro') { it.setAutoCommit(false); it.setReadOnly(true) }")

        then:
        noExceptionThrown()

        when:
        scripts.evaluate("globalConfig.withConnection('ro') { it.prepareStatement('nonsense') }")

        then:
        def e = thrown(Exception)
        e instanceof java.sql.SQLException || e.cause instanceof java.sql.SQLException
    }

    def "#name says why it cannot be opened"() {
        when:
        scripts.evaluate("globalConfig.withSql('$name') { 1 }")

        then:
        def e = thrown(Exception)
        e.message.contains(message)

        where:
        name     || message
        "nope"   || "No datasource named nope. Configured: locked, ro, rw"
        "locked" || "Enter the encryption key"
    }

    def "an encrypted password is usable once the key is entered"() {
        given:
        keySet = true
        sources.locked = sources.ro

        expect:
        scripts.evaluate("globalConfig.withSql('locked') { 1 }") == "1"
    }

    def "page blocks, inline expressions and the playground see it"() {
        given:
        def renderer = new GroovyRenderer({ Optional.empty() }, scripts)
        def block = new FencedCodeBlock()
        block.literal = "cache-enabled: false\n---\nglobalConfig.sqlMaxRows"
        def markdown = new MarkdownRenderer(renderer, null, config, new DatabaseMetadataBlockTranslator(), null)
        Files.writeString(docs.resolve("p.md"), "x")

        expect:
        (renderer.renderResult(block, docs.resolve("c").toString()).get() as HtmlBlock).literal == "7"
        renderer.executeToHtml("globalConfig.sqlMaxRows", "html") == "7"
        markdown.convertMarkdown(new uk.anbu.devnotes.types.Markdown("Rows: [groovy]globalConfig.sqlMaxRows[/groovy]"),
                new MarkdownFile(docs, "p.md"), [:])
                .html().contains("7")
        new GroovyController(scripts).groovyToText("globalConfig.sqlMaxRows").body == "7"
    }

    def "run from the listing, on demand and on schedule, a script file sees it"() {
        given:
        Files.writeString(docs.resolve("job.groovy"), "println 'rows ' + globalConfig.sqlMaxRows")
        def service = new ScriptSchedulerService(config, scripts)
        def logs = { Files.list(docs.resolve("config/groovy-script-logs")).withCloseable { it.toList() } }

        when:
        def listed = new GroovyFileExecuteController(scripts, config).executeFile("", "job.groovy")

        then:
        listed.body.stdout().contains("rows 7")

        when: "Execute Now"
        service.saveSchedules([new uk.anbu.devnotes.types.ScriptSchedule("one", "0 0 0 1 1 ? 2099", "job.groovy")])
        service.executeNow("one")

        then:
        logs().any { Files.readString(it).contains("rows 7") }

        when: "a scheduled run"
        logs().each { Files.delete(it) }
        def data = new JobDataMap([scriptFile: "job.groovy", docsRoot: docs.toString(), scripts: scripts])
        new GroovyScriptJob().execute(Stub(JobExecutionContext) {
            getJobDetail() >> Stub(JobDetail) { getJobDataMap() >> data }
        })

        then:
        logs().any { Files.readString(it).contains("rows 7") }

        cleanup:
        service.scheduler.shutdown(true)
    }
}
