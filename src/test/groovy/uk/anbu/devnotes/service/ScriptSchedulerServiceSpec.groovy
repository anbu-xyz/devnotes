package uk.anbu.devnotes.service

import org.quartz.JobKey
import spock.lang.Specification
import spock.lang.TempDir
import spock.util.concurrent.PollingConditions
import uk.anbu.devnotes.types.ScriptSchedule

import java.nio.file.Files
import java.nio.file.Path

class ScriptSchedulerServiceSpec extends Specification {

    // far enough ahead that nothing fires during a test
    static final String LATER = "0 0 0 1 1 ? 2099"

    @TempDir
    Path docs

    ConfigService configService
    ScriptSchedulerService service

    def setup() {
        configService = Stub(ConfigService) { getDocsDirectory() >> docs.toString() }
        service = new ScriptSchedulerService(configService, new uk.anbu.devnotes.scripting.ScriptEnvironment(configService))
    }

    def cleanup() {
        // Quartz shares one default scheduler per JVM, so it must not outlive the test
        service.scheduler.shutdown(true)
    }

    private Path write(String relativePath, String content) {
        def file = docs.resolve(relativePath)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private Path logFile(String name, String content = "") {
        write("config/groovy-script-logs/$name", content)
    }

    private ScriptSchedule save(String id, String script = "job.groovy", String cron = LATER) {
        def schedule = new ScriptSchedule(id, cron, script)
        service.saveSchedules(service.loadSchedules() + schedule)
        schedule
    }

    private boolean scheduled(String id) {
        service.scheduler.checkExists(new JobKey(id))
    }

    def "creates an empty cron file on first start"() {
        expect:
        Files.exists(docs.resolve("config/cron.yaml"))
        service.loadSchedules() == []
    }

    def "saved schedules are reloaded and scheduled after a restart"() {
        given:
        def schedule = save("a")
        service.scheduler.shutdown(true)

        when:
        service = new ScriptSchedulerService(configService, new uk.anbu.devnotes.scripting.ScriptEnvironment(configService))

        then:
        service.loadSchedules() == [schedule]
        scheduled("a")
    }

    def "an unreadable cron file does not stop the service from starting"() {
        given:
        write("config/cron.yaml", "not: [valid")
        service.scheduler.shutdown(true)

        when:
        service = new ScriptSchedulerService(configService, new uk.anbu.devnotes.scripting.ScriptEnvironment(configService))

        then:
        noExceptionThrown()
    }

    def "an invalid cron expression in the cron file does not stop the service from starting"() {
        given:
        save("bad", "job.groovy", "nonsense")
        service.scheduler.shutdown(true)

        when:
        service = new ScriptSchedulerService(configService, new uk.anbu.devnotes.scripting.ScriptEnvironment(configService))

        then:
        noExceptionThrown()
    }

    def "one unschedulable entry does not stop the others being scheduled: #cron"() {
        given:
        save("bad", "job.groovy", cron)
        save("good")
        service.scheduler.shutdown(true)

        when:
        service = new ScriptSchedulerService(configService, new uk.anbu.devnotes.scripting.ScriptEnvironment(configService))

        then:
        !scheduled("bad")
        scheduled("good")

        where:
        cron << ["nonsense", "0 0 0 1 1 ? 2000"]
    }

    def "a failed assert is logged when running now"() {
        given:
        write("job.groovy", "assert 1 == 2")
        save("a")

        when:
        service.executeNow("a")

        then:
        def name = service.listLogs("job.groovy")[0].fileName()
        service.readLogContent("job.groovy", name).contains("assert 1 == 2")
    }

    def "a scheduled script runs when its trigger fires"() {
        given:
        write("job.groovy", "println 'fired'")

        when:
        service.scheduleJob(new ScriptSchedule("a", "* * * * * ?", "job.groovy"))

        then:
        new PollingConditions(timeout: 10).eventually {
            assert !service.listLogs("job.groovy").isEmpty()
        }
    }

    def "deleting a job reports whether it existed"() {
        given:
        service.scheduleJob(new ScriptSchedule("a", LATER, "job.groovy"))

        expect:
        service.deleteJob("a")
        !service.deleteJob("a")
    }

    def "describes the next run for #cron"() {
        expect:
        service.getNextRunDisplay(cron) == expected

        where:
        cron                 | expected
        LATER                | "2099-01-01 00:00:00"
        "0 0 0 1 1 ? 2000"   | "Never"
        "nonsense"           | "Invalid cron"
    }

    def "updating a schedule saves and reschedules it, leaving the others alone"() {
        given:
        def first = save("a")
        def second = save("b")
        [first, second].each { service.scheduleJob(it) }

        when:
        def updated = service.updateSchedule("a", "0 0 0 2 1 ? 2099", "other.groovy")

        then:
        service.loadSchedules() == [updated, second]
        service.scheduler.getJobDetail(new JobKey("a")).jobDataMap.getString("scriptFile") == "other.groovy"
    }

    def "updating an unknown schedule is rejected"() {
        when:
        service.updateSchedule("missing", LATER, "job.groovy")

        then:
        thrown(IllegalArgumentException)
    }

    def "updating with an invalid cron expression keeps the old schedule"() {
        given:
        def original = save("a")
        service.scheduleJob(original)

        when:
        try {
            service.updateSchedule("a", "nonsense", "job.groovy")
        } catch (RuntimeException ignored) {
        }

        then:
        service.loadSchedules() == [original]
        scheduled("a")
    }

    def "running now writes the output to a log"() {
        given:
        write("scripts/my job.groovy", "println 'to out'; System.err.println 'to err'")
        save("a", "scripts/my job.groovy")
        def originalOut = System.out

        when:
        def ranAt = service.executeNow("a")

        then:
        ranAt ==~ /\d{4}-\d\d-\d\d \d\d:\d\d:\d\d/
        System.out.is(originalOut)
        def logs = service.listLogs("scripts/my job.groovy")
        logs*.fileName()[0].startsWith("my_job.groovy_")
        def content = service.readLogContent("scripts/my job.groovy", logs[0].fileName())
        content.contains("Trigger : Manual")
        content =~ /(?s)--- STDOUT ---.*to out.*--- STDERR ---.*to err/
    }

    def "a failing script is logged instead of thrown"() {
        given:
        write("job.groovy", "throw new RuntimeException('boom')")
        save("a")

        when:
        service.executeNow("a")

        then:
        def name = service.listLogs("job.groovy")[0].fileName()
        service.readLogContent("job.groovy", name).contains("boom")
    }

    def "running an unknown schedule is rejected"() {
        when:
        service.executeNow("missing")

        then:
        thrown(IllegalArgumentException)
    }

    def "running a schedule whose script is missing is rejected"() {
        given:
        save("a", "gone.groovy")

        when:
        service.executeNow("a")

        then:
        thrown(IllegalStateException)
    }

    def "a script path cannot escape the docs directory"() {
        given:
        Files.writeString(docs.parent.resolve("outside-${docs.fileName}.groovy"), "println 'escaped'")
        save("a", "../outside-${docs.fileName}.groovy")

        when:
        service.executeNow("a")

        then:
        thrown(IllegalStateException)

        cleanup:
        Files.deleteIfExists(docs.parent.resolve("outside-${docs.fileName}.groovy"))
    }

    def "lists only this script's logs, newest first"() {
        given:
        logFile("job.groovy_2026-01-01_10-00-00.log")
        logFile("job.groovy_2026-02-01_10-00-00.log")
        logFile("job.groovy_odd.log")
        logFile("other.groovy_2026-03-01_10-00-00.log")
        logFile("job.groovy_notes.txt")

        expect:
        service.listLogs("scripts/job.groovy")*.displayName() ==
                ["odd", "2026-02-01 10:00:00", "2026-01-01 10:00:00"]
    }

    def "last ran is the newest log, or Never"() {
        expect:
        service.getLastRanDisplay("job.groovy") == "Never"

        when:
        logFile("job.groovy_2026-01-01_10-00-00.log")
        logFile("job.groovy_2026-02-01_10-00-00.log")

        then:
        service.getLastRanDisplay("job.groovy") == "2026-02-01 10:00:00"
    }

    def "last ran is Never when the log folder cannot be created"() {
        given:
        write("config/groovy-script-logs", "a file where the folder should be")

        expect:
        service.getLastRanDisplay("job.groovy") == "Never"
    }

    def "clearing logs leaves other scripts' logs alone"() {
        given:
        def mine = logFile("job.groovy_2026-01-01_10-00-00.log")
        def other = logFile("other.groovy_2026-01-01_10-00-00.log")

        when:
        service.clearLogs("job.groovy")

        then:
        !Files.exists(mine)
        Files.exists(other)
    }

    def "reading a log that does not belong to the script is rejected: #name"() {
        when:
        service.readLogContent("job.groovy", name)

        then:
        thrown(IllegalArgumentException)

        where:
        name << ["other.groovy_1.log", "../cron.yaml", "job.groovy_1.txt"]
    }

    def "reading a missing log says so"() {
        expect:
        service.readLogContent("job.groovy", "job.groovy_1.log") == "(Log file not found)"
    }
}
