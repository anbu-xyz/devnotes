package uk.anbu.devnotes.module

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import spock.lang.Specification
import uk.anbu.devnotes.controller.SearchController
import uk.anbu.devnotes.controller.SearchLocationController
import uk.anbu.devnotes.controller.TodoController
import uk.anbu.devnotes.types.Command

class CommandExecutorSpec extends Specification {

    TodoController todo = Mock()
    SearchController search = Mock()
    SearchLocationController location = Mock()
    CommandExecutor executor = new CommandExecutor(todo, search, location)

    def "#name without text redirects to its page"() {
        when:
        def response = executor.executeCommand(new Command(name, text))

        then:
        response.statusCode == HttpStatus.FOUND
        response.headers.getFirst("Location") == target
        0 * _

        where:
        name       | text | target
        "todo"     | ""   | "/markdown?filename=/Todo.md"
        "TODO"     | null | "/markdown?filename=/Todo.md"
        "search"   | ""   | "/search"
        "Search"   | null | "/search"
        "location" | ""   | "/searchLocation"
        "location" | null | "/searchLocation"
    }

    def "todo with text adds an item"() {
        given:
        def created = ResponseEntity.status(HttpStatus.CREATED).build()

        when:
        def response = executor.executeCommand(new Command("todo", "buy milk"))

        then:
        1 * todo.addFleetingItem("buy milk") >> created
        response.is(created)
    }

    def "search with text searches all files and asks for JSON"() {
        when:
        executor.executeCommand(new Command("search", "needle"))

        then:
        1 * search.search("needle", "", false, false, true)
    }

    def "location with text searches file names and asks for JSON"() {
        when:
        executor.executeCommand(new Command("location", "note"))

        then:
        1 * location.searchLocation("note", "", true)
    }

    def "an unknown command is not found"() {
        expect:
        executor.executeCommand(new Command("dance", "now")).statusCode == HttpStatus.NOT_FOUND
    }
}
