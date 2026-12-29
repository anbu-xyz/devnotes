package uk.anbu.devnotes.markdown.code

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.core.WireMockConfiguration
import org.jsoup.Jsoup
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Files
import java.nio.file.Path

import static com.github.tomakehurst.wiremock.client.WireMock.*

class RestBlockTranslatorFailureSpec extends Specification {

    @Shared
    WireMockServer server

    @TempDir
    Path docs

    def setupSpec() {
        server = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort().dynamicHttpsPort())
        server.start()
    }

    def cleanupSpec() {
        server.stop()
    }

    def setup() {
        server.resetAll()
    }

    private void respond(String body, int status = 200) {
        server.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(status).withBody(body)))
    }

    private def render(String extra = "", MarkdownFile file = null, String url = "http://localhost:${server.port()}/x") {
        Jsoup.parse(new RestBlockTranslator().translate("url: \"$url\"\n$extra", file).get().literal)
    }

    private String error(String extra = "", String url = "http://localhost:${server.port()}/x") {
        render(extra, null, url).select(".rest-block-error").text()
    }

    private List<Path> cacheFiles() {
        Files.list(docs).withCloseable { it.toList() }.findAll { it.toString().endsWith(".output") }
    }

    def "invalid YAML is reported"() {
        expect:
        new RestBlockTranslator().translate("url: [", null).get().literal.contains("Error parsing YAML")
    }

    def "a connection that fails is reported: #url"() {
        expect:
        error("", url).startsWith("Network error")

        where:
        url << ["http://localhost:1/x", "not a url"]
    }

    def "a slow response times out"() {
        given:
        server.stubFor(any(anyUrl()).willReturn(aResponse().withFixedDelay(3000)))

        expect:
        error("timeout-seconds: 1\n").startsWith("Network error")
    }

    def "a long error response is shortened and not cached"() {
        given:
        respond("e" * 500, 503)

        when:
        def message = render("", new MarkdownFile(docs, "page.md")).text()

        then:
        message == "HTTP 503: " + "e" * 200 + "..."
        cacheFiles() == []
    }

    def "sends a #method request"() {
        given:
        respond("[1]")

        when:
        render("method: $method\n$body")

        then:
        server.findAll(anyRequestedFor(anyUrl()))[0].method.value() == sent

        where:
        method   | body        | sent
        "put"    | "body: hi"  | "PUT"
        "PATCH"  | "body: hi"  | "PATCH"
        "DELETE" | ""          | "DELETE"
        "POST"   | ""          | "POST"
        "other"  | ""          | "GET"
    }

    def "a self-signed certificate is rejected by default"() {
        given:
        respond("[1]")
        def url = "https://localhost:${server.httpsPort()}/x"

        expect:
        error("", url).startsWith("Network error")
    }

    def "turning verification off accepts a certificate for another host name"() {
        given:
        respond("[1]")
        def url = "https://localhost:${server.httpsPort()}/x"

        expect:
        render("tls-verify: false\n", null, url).select(".rest-block-table").size() == 1
    }

    def "a JSONPath matching nothing is reported"() {
        given:
        respond('{"a":1}')

        expect:
        error('jsonpath: "$.missing"\n').startsWith("JSONPath error")
    }

    def "an empty result says so: #body"() {
        given:
        respond(body)

        expect:
        render().text() == "(no results)"

        where:
        body << ["[]", "null"]
    }

    def "shows nulls, nested values and survives an invalid number format"() {
        given:
        respond('[{"n":1234.5,"z":null,"m":{"k":null,"deep":{"a":1}},"l":[null,[2]]}, 7]')

        when:
        def text = render('column-formats:\n  N:\n    number-format: "#.#.#"\n').text()

        then:
        text.contains("1,234.5")
        text.contains("(null)")
        text.contains('{"a":1}')
        text.contains("[2]")
    }

    def "a template type other than jte falls back to a table"() {
        given:
        respond("[1]")

        expect:
        render("output:\n  template-type: other\n  template: hello\n").select(".rest-block-table").size() == 1
    }

    def "a broken template is reported"() {
        given:
        respond("[1]")

        expect:
        error('output:\n  template-type: jte\n  template: "@if("\n').startsWith("Error rendering template")
    }

    def "a broken template is not cached"() {
        given:
        respond("[1]")

        when:
        render('output:\n  template-type: jte\n  template: "@if("\n', new MarkdownFile(docs, "page.md"))

        then:
        cacheFiles() == []
    }

    def "an unreadable cache is ignored and the request repeated"() {
        given:
        respond("[1]")
        def file = new MarkdownFile(docs, "page.md")
        render("", file)
        def cache = cacheFiles()[0]
        Files.delete(cache)
        Files.createDirectory(cache)

        expect:
        render("", file).select(".rest-block-table").size() == 1
        server.findAll(anyRequestedFor(anyUrl())).size() == 2
    }

    def "settings left empty take their defaults: #extra"() {
        given:
        respond('[{"a":1}]')

        expect:
        render(extra).select(".rest-block-number").text() == "1"

        where:
        extra | _
        "method:\n" | _
        "headers:\n" | _
        "column-formats:\n" | _
        "jsonpath: ' '\n" | _
        "timeout-seconds: 0\n" | _
        "output:\n  template-type: jte\n" | _
        "options:\n  row-limit: 0\n  columns: []\n" | _
    }

    def "the default timeout also applies when certificates are not verified"() {
        given:
        respond("[1]")

        expect:
        render("tls-verify: false\ntimeout-seconds: 0\n", null, "https://localhost:${server.httpsPort()}/x")
                .select(".rest-block-table").size() == 1
    }

    def "a number format applies only to the column it names"() {
        given:
        respond('[{"a":1,"b":2,"c":3}]')

        expect:
        render('column-formats:\n  B:\n    number-format: "0.00"\n  c: {}\n')
                .select(".rest-block-number")*.text() == ["1", "2.00", "3"]
    }

    def "a list mixing objects, values and nulls keeps every item"() {
        given:
        respond('[{"value":"first"}, 2, null]')

        expect:
        render().select("tbody td")*.text() == ["first", "2", ""]
    }

    def "a single value is shown as one row"() {
        given:
        respond('{"a":"only"}')

        expect:
        render('jsonpath: "$.a"\n').select("tbody td")*.text() == ["only"]
    }
}
