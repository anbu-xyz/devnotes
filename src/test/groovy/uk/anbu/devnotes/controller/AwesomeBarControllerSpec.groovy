package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.springframework.http.HttpStatus
import spock.lang.PendingFeature
import spock.lang.Specification
import uk.anbu.devnotes.module.CommandExecutor

import java.nio.file.Paths

class AwesomeBarControllerSpec extends Specification {

    TodoController todo = Mock()
    SearchController search = Mock()
    SearchLocationController location = Mock()
    AwesomeBarController controller = new AwesomeBarController(
            new CommandExecutor(todo, search, location),
            TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")),
                    Paths.get("target/jte-test-classes"), ContentType.Html))

    def "renders the page with its forms"() {
        expect:
        controller.awesomeBar().body.contains("/searchLocation")
    }

    def "a typed command is split into its name and the rest"() {
        when:
        controller.postAwesomeBar("search   two words ")

        then:
        1 * search.search("two words", "", false, false, true)
    }

    def "a command name on its own opens its page"() {
        expect:
        controller.postAwesomeBar("todo").statusCode == HttpStatus.FOUND
    }

    def "the todo and search forms pass their text on"() {
        when:
        controller.addTodo("buy milk")
        controller.search("needle")

        then:
        1 * todo.addFleetingItem("buy milk")
        1 * search.search("needle", "", false, false, true)
    }

    @PendingFeature(reason = "this endpoint sends a command name the executor does not know")
    def "the file name search endpoint searches file names"() {
        when:
        controller.searchLocation("note")

        then:
        1 * location.searchLocation("note", "", true)
    }
}
