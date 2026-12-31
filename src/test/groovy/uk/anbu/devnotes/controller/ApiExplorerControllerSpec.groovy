package uk.anbu.devnotes.controller

import spock.lang.Specification
import uk.anbu.devnotes.TestTemplates

class ApiExplorerControllerSpec extends Specification {

    def "the page uses Swagger UI files that the app has"() {
        when:
        def body = new ApiExplorerController(TestTemplates.ENGINE).explorer().body
        def files = (body =~ /(?:href|src)="(\/[^"]+\.(?:js|css))"/).collect { it[1] }

        then:
        files.size() == 3
        files.every {
            getClass().getResource(it.startsWith("/webjars/") ? "/META-INF/resources$it" : "/static$it") != null
        }
    }
}
