package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.util.LinkedMultiValueMap
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.AwesomeBarService
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.types.AwesomeCommand

import java.nio.file.Files
import java.nio.file.Path

class AwesomeBarControllerSpec extends Specification {

    @TempDir
    Path docs

    def config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    def service = new AwesomeBarService(config)
    def controller = new AwesomeBarController(service, TemplateEngine.createPrecompiled(ContentType.Html))
    def go = new GoController(service, config, new TodoController(config))

    private static MockHttpServletRequest request(Map<String, String> headers = [:], String method = "GET") {
        def request = new MockHttpServletRequest(method, "/go")
        request.scheme = "https"
        request.addHeader("Host", "localhost:8443")
        headers.each { name, value -> request.addHeader(name, value) }
        request
    }

    private String location(String line) {
        go.go(line, request()).headers.getFirst("Location")
    }

    private static form(List<List<String>> rows) {
        def form = new LinkedMultiValueMap<String, String>()
        rows.each { keywords, action, url ->
            form.add("keywords", keywords)
            form.add("action", action)
            form.add("url", url)
        }
        form
    }

    def "'#line' goes to #target"() {
        given:
        Files.createDirectories(docs.resolve("notes"))
        Files.writeString(docs.resolve("notes/Release Notes.md"), "# R")

        expect:
        location(line) == target

        where:
        line                    || target
        ""                      || "/"
        "?"                     || "/"
        "instrument"            || "/search?q=instrument"
        "trade instrument"      || "/search?q=trade%20instrument"
        "search a&b c"          || "/search?q=a%26b%20c"
        "S instrument"          || "/search?q=instrument"
        "?todo list"            || "/search?q=todo%20list"
        "locate instrument"     || "/searchLocation?q=instrument"
        "search"                || "/awesome-bar"
        "l"                     || "/awesome-bar"
        "help"                  || "/awesome-bar"
        "open"                  || "/"
        "open release notes"    || "/markdown?filename=notes%2FRelease%20Notes.md"
        "o Not Written"         || "/markdown?filename=Not%20Written.md"
        "open ../secret"        || "/search?q=..%2Fsecret"
        "todo"                  || "/markdown?filename=Todo.md"
        "g java records & more" || "https://www.google.com/search?q=java%20records%20%26%20more"
        "g"                     || "https://www.google.com/"
        "jwt"                   || "/tools/jwt"
        "JWT abc.def.ghi"       || "/tools/jwt"
        "?jwt expiry"           || "/search?q=jwt%20expiry"
        "b64"                   || "/base64"
        "b64 hello & bye"       || "/base64?text=hello%20%26%20bye"
        "B64D"                  || "/base64"
        "b64d a+b/c="           || "/base64?encoded=a%2Bb%2Fc%3D"
    }

    def "the old command address leads to the new one"() {
        expect:
        go.oldCommand("todo buy milk").headers.getFirst("Location") == "/go?q=todo%20buy%20milk"
    }

    def "a todo is added once and the todo page shown"() {
        when:
        def response = go.go("todo buy milk", request(["Sec-Fetch-Dest": "document"]))

        then:
        response.headers.getFirst("Location") == "/markdown?filename=Todo.md"
        Files.readString(docs.resolve("Todo.md")).count("buy milk") == 1
    }

    def "no todo is added for #what"() {
        when:
        def response = go.go("t buy milk", request(headers, method))

        then:
        response.statusCode.value() == 503
        !Files.exists(docs.resolve("Todo.md"))

        where:
        what                      | headers                                   | method
        "a page loaded ahead"     | ["Sec-Purpose": "prefetch;prerender"]     | "GET"
        "an older prefetch"       | ["Purpose": "prefetch"]                   | "GET"
        "an image on a page"      | ["Sec-Fetch-Dest": "image"]               | "GET"
        "a check of the address"  | [:]                                       | "HEAD"
    }

    def "the settings page shows the commands and the browser's search address"() {
        when:
        def body = controller.settings(false, request()).body

        then:
        body.contains('value="search, s"')
        body.contains("https://www.google.com/search?q=%s")
        body.contains("https://localhost:8443/go?q=%s")
    }

    def "saved commands replace the standard ones"() {
        when:
        def response = controller.save(form([
                ["find, f", "search", ""],
                ["gh", "web", "https://github.com/search?q=%s"],
                ["", "web", "https://dropped.example/%s"]]), request())

        then:
        response.statusCode.value() == 302
        service.load().commands() == [
                new AwesomeCommand(["find", "f"], AwesomeCommand.Action.SEARCH, ""),
                new AwesomeCommand(["gh"], AwesomeCommand.Action.WEB, "https://github.com/search?q=%s"),
                new AwesomeCommand(["b64"], AwesomeCommand.Action.BASE64_ENCODE, ""),
                new AwesomeCommand(["b64d"], AwesomeCommand.Action.BASE64_DECODE, ""),
                new AwesomeCommand(["jwt"], AwesomeCommand.Action.JWT, "")]
        location("f x") == "/search?q=x"
        location("gh x") == "https://github.com/search?q=x"
        location("g x") == "/search?q=g%20x"

        when:
        controller.reset()

        then:
        service.load().commands() == AwesomeBarService.DEFAULTS
    }

    def "a renamed Base64 command is kept, and a taken keyword is not reused"() {
        when:
        controller.save(form([
                ["enc", "base64-encode", ""],
                ["B64D", "search", ""]]), request())

        then:
        service.load().commands() == [
                new AwesomeCommand(["enc"], AwesomeCommand.Action.BASE64_ENCODE, ""),
                new AwesomeCommand(["B64D"], AwesomeCommand.Action.SEARCH, ""),
                new AwesomeCommand(["jwt"], AwesomeCommand.Action.JWT, "")]
        location("enc x") == "/base64?text=x"
        location("b64d x") == "/search?q=x"
    }

    def "#problem is refused and what was typed is kept"() {
        when:
        def response = controller.save(form(rows), request())

        then:
        response.body.contains(message)
        response.body.contains("value=\"${rows[0][0]}\"")
        !Files.exists(docs.resolve("config/awesome-bar.yaml"))

        where:
        problem                  | rows                                              || message
        "a repeated keyword"     | [["a", "search", ""], ["A", "locate", ""]]        || "is used twice"
        "a leading ?"            | [["?a", "search", ""]]                            || "does not start with"
        "a script address"       | [["a", "web", 'javascript:alert(%s)']]            || "must start with"
        "an address without %s"  | [["a", "web", "https://example.com/"]]            || "must start with"
        "a protocol-less host"   | [["a", "web", "//example.com/%s"]]                || "must start with"
    }

    def "an unreadable settings file leaves the standard commands working"() {
        given:
        Files.createDirectories(docs.resolve("config"))
        Files.writeString(docs.resolve("config/awesome-bar.yaml"), "commands: [ nonsense")

        expect:
        location("s x") == "/search?q=x"
        controller.settings(false, request()).body.contains("Could not read")
    }

    def "browsers are told where to search"() {
        expect:
        controller.openSearch(request()).body.contains('template="https://localhost:8443/go?q={searchTerms}"')
    }
}
