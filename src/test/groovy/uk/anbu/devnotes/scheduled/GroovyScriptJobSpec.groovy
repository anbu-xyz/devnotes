package uk.anbu.devnotes.scheduled

import org.quartz.JobDataMap
import org.quartz.JobDetail
import org.quartz.JobExecutionContext
import org.quartz.JobExecutionException
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

class GroovyScriptJobSpec extends Specification {

    @TempDir
    Path docs

    private void run(String scriptFile) {
        def data = new JobDataMap([scriptFile: scriptFile, docsRoot: docs.toString(),
                                   scripts   : new uk.anbu.devnotes.scripting.ScriptEnvironment(null)])
        def context = Stub(JobExecutionContext) {
            getJobDetail() >> Stub(JobDetail) { getJobDataMap() >> data }
        }
        new GroovyScriptJob().execute(context)
    }

    private List<Path> logs() {
        def dir = docs.resolve("config/groovy-script-logs")
        Files.exists(dir) ? Files.list(dir).withCloseable { it.toList() } : []
    }

    private Path gitIgnore() {
        docs.resolve("config/.gitignore")
    }

    def "writes the script's output to a log and keeps logs out of git"() {
        given:
        Files.writeString(docs.resolve("job.groovy"), "println 'to out'; System.err.println 'to err'")
        def originalOut = System.out

        when:
        run("job.groovy")

        then:
        System.out.is(originalOut)
        logs().size() == 1
        def content = Files.readString(logs()[0])
        content.contains("Trigger : Scheduled")
        content =~ /(?s)--- STDOUT ---.*to out.*--- STDERR ---.*to err/
        Files.readString(gitIgnore()) == "groovy-script-logs/\n"
    }

    def "adds the ignore entry once to an existing .gitignore: #before"() {
        given:
        Files.writeString(docs.resolve("job.groovy"), "1")
        Files.createDirectories(docs.resolve("config"))
        Files.writeString(gitIgnore(), before)

        when:
        run("job.groovy")

        then:
        Files.readString(gitIgnore()) == after

        where:
        before                 | after
        "secret\n"             | "secret\ngroovy-script-logs/\n"
        "secret"               | "secret\ngroovy-script-logs/\n"
        "groovy-script-logs\n" | "groovy-script-logs\n"
    }

    def "a missing script fails the job"() {
        when:
        run("gone.groovy")

        then:
        thrown(JobExecutionException)
    }

    def "a failing script fails the job and restores the output streams"() {
        given:
        Files.writeString(docs.resolve("job.groovy"), "throw new RuntimeException('boom')")
        def originalOut = System.out

        when:
        run("job.groovy")

        then:
        def error = thrown(JobExecutionException)
        error.cause.message == "boom"
        System.out.is(originalOut)
    }

    def "a failing script still leaves a log"() {
        given:
        Files.writeString(docs.resolve("job.groovy"), "throw new RuntimeException('boom')")

        when:
        try {
            run("job.groovy")
        } catch (JobExecutionException ignored) {
        }

        then:
        logs().size() == 1
        Files.readString(logs()[0]).contains("boom")
    }

    def "a failed assert is logged and fails the job"() {
        given:
        Files.writeString(docs.resolve("job.groovy"), "assert 1 == 2")

        when:
        run("job.groovy")

        then:
        thrown(JobExecutionException)
        Files.readString(logs()[0]).contains("assert 1 == 2")
    }
}
