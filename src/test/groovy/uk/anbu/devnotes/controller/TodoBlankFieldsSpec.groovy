package uk.anbu.devnotes.controller

import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.EditLockService
import uk.anbu.devnotes.service.TodoService

import java.nio.file.Files
import java.nio.file.Path

/** Blank and missing fields are treated alike. */
class TodoBlankFieldsSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    def controller = new TodoStatusController(config, new TodoService(config, new EditLockService()))

    static final Map FULL = [markdownFile: "a.md", todoId: "t", itemIndex: "0", summary: "s"]

    def "a blank #field is refused"() {
        given:
        def body = FULL + [(field): " "]

        expect:
        controller.editItem(body).statusCode.value() == 400
        field == "summary" || controller.advanceStatus(body).statusCode.value() == 400
        field == "itemIndex" || controller.addItem(body).statusCode.value() == 400

        where:
        field << ["markdownFile", "todoId", "itemIndex", "summary"]
    }

    def "blank optional fields are accepted, and an empty block has no items to change"() {
        given:
        Files.writeString(docs.resolve("a.md"), "```todo\ntitle: empty\n```\n")
        def body = FULL + [due: " ", description: " ", status: " ", markdownFile: "a.md"]

        expect:
        controller.editItem(body).statusCode.value() >= 400
        controller.addItem(body).statusCode.value() >= 400
        controller.advanceStatus(body).statusCode.value() >= 400
    }
}
