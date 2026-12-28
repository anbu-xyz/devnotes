package uk.anbu.devnotes.filter

import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import spock.lang.Specification

class LocalOriginFilterSpec extends Specification {

    def filter = new LocalOriginFilter(["localhost", "127.0.0.1", "[::1]"])

    private boolean passes(String method, String path, Map<String, String> headers) {
        def request = new MockHttpServletRequest(method, path)
        request.scheme = "https"
        headers.each { name, value -> request.addHeader(name, value) }
        def chain = new MockFilterChain()
        filter.doFilter(request, new MockHttpServletResponse(), chain)
        chain.request != null
    }

    private static Map<String, String> navigation(String site) {
        ["Host": "localhost:8443", "Sec-Fetch-Site": site, "Sec-Fetch-Mode": "navigate", "Sec-Fetch-Dest": "document"]
    }

    def "allows #method with #headers"() {
        expect:
        passes(method, "/markdown", headers)

        where:
        method | headers
        "GET"  | [:]
        "GET"  | ["Host": "localhost:8443"]
        "GET"  | ["Host": "[::1]:8443"]
        "POST" | ["Host": "localhost:8443", "Origin": "https://localhost:8443", "Sec-Fetch-Site": "same-origin"]
        "GET"  | navigation("none")
        "GET"  | navigation("cross-site")
    }

    def "blocks #method #path with #headers"() {
        expect:
        !passes(method, path, headers)

        where:
        method | path                   | headers
        "GET"  | "/markdown"            | ["Host": "evil.example:8443"]
        "GET"  | "/markdown"            | ["Host": "localhost.evil.example"]
        "POST" | "/groovyToText"        | ["Host": "localhost:8443", "Origin": "https://evil.example"]
        "POST" | "/groovyToText"        | ["Host": "localhost:8443", "Origin": "null"]
        "POST" | "/groovyToText"        | ["Host": "localhost:8443", "Origin": "https://localhost:3000"]
        "POST" | "/groovyToText"        | navigation("cross-site")
        "GET"  | "/markdown"            | ["Host": "localhost:8443", "Sec-Fetch-Site": "cross-site", "Sec-Fetch-Mode": "no-cors"]
        "GET"  | "/awesome-bar/command" | navigation("cross-site")
        "GET"  | "/go"                  | navigation("cross-site")
        "GET"  | "/go"                  | navigation("same-site")
        "GET"  | "/markdown"            | navigation("same-site") + ["Sec-Fetch-Dest": "iframe"]
    }
}
