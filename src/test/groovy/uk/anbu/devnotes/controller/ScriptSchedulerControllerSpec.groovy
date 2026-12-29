package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.jsoup.Jsoup
import org.springframework.http.HttpStatus
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.ScriptSchedulerService

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class ScriptSchedulerControllerSpec extends Specification {

    static final String LATER = "0 0 0 1 1 ? 2099"

    @TempDir
    Path docs

    ScriptSchedulerService service
    ScriptSchedulerController controller

    def setup() {
        def configService = Stub(ConfigService) { getDocsDirectory() >> docs.toString() }
        service = new ScriptSchedulerService(configService, new uk.anbu.devnotes.scripting.ScriptEnvironment(configService))
        def te = TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")),
                Paths.get("target/jte-test-classes"), ContentType.Html)
        controller = new ScriptSchedulerController(te, service)
        Files.writeString(docs.resolve("job.groovy"), "println 'hello'")
    }

    def cleanup() {
        service.scheduler.shutdown(true)
    }

    private String add(String script = "job.groovy") {
        assert controller.addSchedule(LATER, script).statusCode == HttpStatus.OK
        service.loadSchedules().last().id()
    }

    private void breakCronFile() {
        Files.writeString(docs.resolve("config/cron.yaml"), "not: [valid")
    }

    def "the page lists saved schedules with their next run"() {
        given:
        add()

        when:
        def response = controller.showScheduler()

        then:
        response.statusCode == HttpStatus.OK
        def text = Jsoup.parse(response.body).text()
        text.contains("job.groovy")
        text.contains("2099-01-01 00:00:00")
    }

    def "adding returns the new item and saves it"() {
        when:
        def response = controller.addSchedule(LATER, "job.groovy")

        then:
        response.statusCode == HttpStatus.OK
        response.body.contains("job.groovy")
        service.loadSchedules()*.scriptFile() == ["job.groovy"]
    }

    def "adding an invalid cron expression is an error"() {
        expect:
        controller.addSchedule("nonsense", "job.groovy").statusCode == HttpStatus.INTERNAL_SERVER_ERROR
    }

    def "a rejected cron expression is not saved"() {
        when:
        controller.addSchedule("nonsense", "job.groovy")

        then:
        service.loadSchedules() == []
    }

    def "deleting removes the schedule"() {
        given:
        def id = add()

        when:
        def response = controller.deleteSchedule(id)

        then:
        response.statusCode == HttpStatus.OK
        service.loadSchedules() == []
        controller.deleteSchedule(id).statusCode == HttpStatus.NOT_FOUND
    }

    def "a saved entry that could not be scheduled can still be deleted"() {
        given:
        service.saveSchedules([new uk.anbu.devnotes.types.ScriptSchedule("bad", "nonsense", "job.groovy")])

        expect:
        controller.deleteSchedule("bad").statusCode == HttpStatus.OK
        service.loadSchedules() == []
    }

    def "the empty message is shown only without schedules"() {
        when:
        def empty = controller.emptyMessage.body
        add()
        def populated = controller.emptyMessage.body

        then:
        Jsoup.parse(empty).text() != ""
        Jsoup.parse(populated).text() == ""
    }

    def "running now returns the run time and updates the last run"() {
        given:
        def id = add()

        when:
        def response = controller.executeNow(id)

        then:
        response.statusCode == HttpStatus.OK
        controller.getLastRan(id).body.lastRan == response.body.displayName
    }

    def "running an unknown schedule or a missing script is a bad request"() {
        given:
        def id = add("gone.groovy")

        expect:
        controller.executeNow("missing").statusCode == HttpStatus.BAD_REQUEST
        controller.executeNow(id).statusCode == HttpStatus.BAD_REQUEST
    }

    def "editing saves the change"() {
        given:
        def id = add()

        when:
        def response = controller.editSchedule(id, LATER, "other.groovy")

        then:
        response.statusCode == HttpStatus.OK
        response.body.contains("other.groovy")
        service.loadSchedules()*.scriptFile() == ["other.groovy"]
    }

    def "editing an unknown schedule is not found, a bad expression is an error"() {
        given:
        def id = add()

        expect:
        controller.editSchedule("missing", LATER, "job.groovy").statusCode == HttpStatus.NOT_FOUND
        controller.editSchedule(id, "nonsense", "job.groovy").statusCode == HttpStatus.INTERNAL_SERVER_ERROR
    }

    def "logs can be listed, read and cleared"() {
        given:
        def id = add()
        controller.executeNow(id)

        when:
        def name = controller.listLogs(id).body[0].fileName()

        then:
        controller.getLogContent(id, name).body.contains("hello")
        controller.getLogContent(id, "other.log").statusCode == HttpStatus.BAD_REQUEST
        controller.clearLogs(id).statusCode == HttpStatus.OK
        controller.listLogs(id).body == []
    }

    def "log and last-run requests for an unknown schedule are not found"() {
        expect:
        controller.listLogs("missing").statusCode == HttpStatus.NOT_FOUND
        controller.clearLogs("missing").statusCode == HttpStatus.NOT_FOUND
        controller.getLogContent("missing", "x.log").statusCode == HttpStatus.NOT_FOUND
        controller.getLastRan("missing").statusCode == HttpStatus.NOT_FOUND
    }

    def "an unreadable cron file gives a server error on every request"() {
        given:
        breakCronFile()

        expect:
        [controller.showScheduler(),
         controller.emptyMessage,
         controller.addSchedule(LATER, "job.groovy"),
         controller.executeNow("a"),
         controller.editSchedule("a", LATER, "job.groovy"),
         controller.listLogs("a"),
         controller.clearLogs("a"),
         controller.getLogContent("a", "x.log"),
         controller.getLastRan("a")]*.statusCode.every { it == HttpStatus.INTERNAL_SERVER_ERROR }
    }
}
