package uk.anbu.devnotes.controller

import org.springframework.http.HttpStatus
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.EditLockService
import uk.anbu.devnotes.service.TodoService

import java.nio.file.Files
import java.nio.file.Path

import static uk.anbu.devnotes.util.FileBasedCache.generateHash

class TodoStatusControllerFailureSpec extends Specification {

    static final String YAML = "items:\n  - summary: Task"

    @TempDir
    Path tempDir

    TodoStatusController controller

    def setup() {
        def config = Stub(ConfigService) { getDocsDirectory() >> tempDir.toString() }
        controller = new TodoStatusController(config, new TodoService(config, new EditLockService()))
        Files.createDirectory(tempDir.resolve("folder"))
    }

    private String write(String... blocks) {
        Files.writeString(tempDir.resolve("notes.md"), blocks.collect { "```todo\n$it\n```\n" }.join("\n"))
        "notes.md"
    }

    private Map body(Map changes = [:]) {
        [markdownFile: "notes.md", todoId: generateHash(YAML), itemIndex: 0, summary: "s"] + changes
    }

    def "#action rejects a request with #problem"() {
        expect:
        controller."$action"(body(changes)).statusCode == HttpStatus.BAD_REQUEST

        where:
        action          | problem          | changes
        "advanceStatus" | "a blank file"   | [markdownFile: " "]
        "advanceStatus" | "no item"        | [itemIndex: null]
        "addItem"       | "no block"       | [todoId: null]
        "editItem"      | "no file"        | [markdownFile: null]
        "editItem"      | "no block"       | [todoId: ""]
        "editItem"      | "no item"        | [itemIndex: null]
        "saveFilters"   | "a blank block"  | [todoId: " "]
    }

    def "#action does not find a folder"() {
        expect:
        controller."$action"(body(markdownFile: "folder")).statusCode == HttpStatus.NOT_FOUND

        where:
        action << ["advanceStatus", "addItem", "editItem", "saveFilters"]
    }

    def "#action leaves the file alone when item #index does not exist"() {
        given:
        write(YAML)
        def before = Files.readString(tempDir.resolve("notes.md"))

        when:
        def response = controller."$action"(body(itemIndex: index))

        then:
        response.statusCode == HttpStatus.INTERNAL_SERVER_ERROR
        Files.readString(tempDir.resolve("notes.md")) == before

        where:
        action          | index
        "advanceStatus" | -1
        "advanceStatus" | 1
        "editItem"      | -1
        "editItem"      | 1
    }

    def "#action changes only the chosen block"() {
        given:
        write("items:\n  - summary: Other", YAML)

        when:
        def response = controller."$action"(body())

        then:
        response.statusCode == HttpStatus.OK
        Files.readString(tempDir.resolve("notes.md")).startsWith("```todo\nitems:\n  - summary: Other\n```\n")

        where:
        action << ["advanceStatus", "addItem", "editItem", "saveFilters"]
    }

    def "#action stores the status #status as #stored"() {
        given:
        write(YAML)

        when:
        controller."$action"(body(status: status, due: "2030-01-02", description: "more"))

        then:
        def text = Files.readString(tempDir.resolve("notes.md"))
        text.contains("status: $stored")
        text.contains("2030-01-02")

        where:
        action     | status        | stored
        "addItem"  | "in-progress" | "in-progress"
        "addItem"  | "completed"   | "completed"
        "addItem"  | "nonsense"    | "not-started"
        "editItem" | "in-progress" | "in-progress"
        "editItem" | "completed"   | "completed"
        "editItem" | "nonsense"    | "not-started"
    }

    def "adding to a block without items creates the list"() {
        given:
        def yaml = "title: Empty"
        write(yaml)

        expect:
        controller.addItem(body(todoId: generateHash(yaml))).statusCode == HttpStatus.OK
        Files.readString(tempDir.resolve("notes.md")).contains("summary: s")
    }

    def "each filter can be hidden on its own: #hidden"() {
        given:
        write(YAML)

        when:
        controller.saveFilters(body((hidden): false))

        then:
        Files.readString(tempDir.resolve("notes.md")).contains("$hidden: false")

        where:
        hidden << ["not-started", "in-progress", "completed"]
    }

    def "#action reports an invalid date or block without changing the file"() {
        given:
        def yaml = "items: [unclosed"
        write(yaml)
        def before = Files.readString(tempDir.resolve("notes.md"))

        expect:
        controller."$action"(body(todoId: generateHash(yaml), due: "soon")).statusCode == HttpStatus.INTERNAL_SERVER_ERROR
        Files.readString(tempDir.resolve("notes.md")) == before

        where:
        action << ["advanceStatus", "addItem", "editItem", "saveFilters"]
    }
}
