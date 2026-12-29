package uk.anbu.devnotes.controller

import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.PomodoroService
import uk.anbu.devnotes.service.PomodoroService.PomodoroConfig
import uk.anbu.devnotes.service.PomodoroService.PomodoroState

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.ZoneOffset

class PomodoroControllerSpec extends Specification {

    @TempDir
    Path docs

    Path base
    def service = new PomodoroService(Stub(ConfigService) { getDocsDirectory() >> { (base ?: docs).toString() } })
    def controller = new PomodoroController(TestTemplates.ENGINE, service)

    def "shows the timer, creating its settings the first time"() {
        expect:
        controller.pomodoroPage().statusCode.value() == 200
        Files.exists(docs.resolve("config/pomodoro.yaml"))
        Files.readString(docs.resolve("config/.gitignore")).contains("pomodoro.yaml")
        service.loadPomodoroConfig().state() == PomodoroState.NOT_STARTED
    }

    def "starting the timer counts down from then, never below zero"() {
        given:
        Files.createDirectories(docs.resolve("config"))
        Files.writeString(docs.resolve("config/.gitignore"), "other")

        expect:
        controller.startPomodoro(600).body.updateTimestamp != null
        service.loadPomodoroConfig().timeLeftInSeconds() >= 590
        Files.readString(docs.resolve("config/.gitignore")) == "other\npomodoro.yaml"

        when:
        controller.pomodoro(new PomodoroConfig(LocalDateTime.now(ZoneOffset.UTC).minusHours(1), 60,
                PomodoroState.RUNNING))

        then:
        service.loadPomodoroConfig().timeLeftInSeconds() == 0
    }

    def "a saved state without a time is stamped now"() {
        expect:
        controller.pomodoro(new PomodoroConfig(null, 100, PomodoroState.PAUSED)).statusCode.value() == 200
        service.loadPomodoroConfig().updateTimestamp() != null
        service.loadPomodoroConfig().timeLeftInSeconds() == 100
    }

    def "a docs folder that cannot be written is reported"() {
        given:
        base = Files.writeString(docs.resolve("a-file"), "x")

        expect:
        controller.pomodoroPage().statusCode.value() == 500
        controller.pomodoro(new PomodoroConfig(null, 1, PomodoroState.PAUSED)).statusCode.value() == 500
        controller.startPomodoro(1).statusCode.value() == 500
    }
}
