package uk.anbu.devnotes.controller

import spock.lang.Specification
import uk.anbu.devnotes.service.EditLockService

class EditLockControllerSpec extends Specification {

    def controller = new EditLockController(new EditLockService())

    def "one editor holds a page until it lets go or another forces it"() {
        expect:
        controller.acquire("a.md", "one", false).body.acquired()
        !controller.acquire("a.md", "two", false).body.acquired()
        controller.heartbeat("a.md", "one").body.alive()

        when:
        controller.release("a.md", "one")

        then:
        controller.acquire("a.md", "two", false).body.acquired()
        controller.acquire("a.md", "one", true).body.acquired()
        !controller.heartbeat("a.md", "two").body.alive()
    }

    def "a file name and a token are both needed: '#filename' '#token'"() {
        expect:
        controller.acquire(filename, token, false).statusCode.value() == 400
        controller.heartbeat(filename, token).statusCode.value() == 400
        controller.release(filename, token).statusCode.value() == 200

        where:
        filename | token
        null     | "t"
        " "      | "t"
        "a.md"   | null
        "a.md"   | " "
    }
}
