package uk.anbu.devnotes.filter

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.web.server.autoconfigure.ServerProperties
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockFilterChain
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

/** The shipped configuration must only accept connections from this machine. */
@SpringBootTest(classes = DevnotesApplication)
class LocalOnlyAccessSpec extends Specification {

    @Autowired
    IpWhitelistFilter filter

    @Autowired
    ServerProperties server

    def "listens on the loopback address only"() {
        expect:
        server.address.hostAddress == "127.0.0.1"
    }

    def "a request from #address is #outcome"() {
        given:
        def request = new MockHttpServletRequest(remoteAddr: address)
        def response = new MockHttpServletResponse()
        def chain = new MockFilterChain()

        when:
        filter.doFilter(request, response, chain)

        then:
        response.status == status
        (chain.request != null) == (status == 200)

        where:
        address           | status | outcome
        "127.0.0.1"       | 200    | "accepted"
        "0:0:0:0:0:0:0:1" | 200    | "accepted"
        "192.168.1.103"   | 403    | "rejected"
        "10.0.0.5"        | 403    | "rejected"
    }
}
