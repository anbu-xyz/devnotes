package uk.anbu.devnotes.controller

import org.springframework.mock.web.MockHttpSession
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.FlashCardService

import java.nio.file.Files
import java.nio.file.Path

class FlashCardEdgesSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    def service = new FlashCardService(config)
    def controller = new FlashCardController(service, TestTemplates.ENGINE)

    private void card(String path, String extra = "") {
        def file = docs.resolve("config/flashcards/$path")
        Files.createDirectories(file.parent)
        Files.writeString(file, "question: q\nanswer: a\n$extra")
    }

    def "a random session skips cards that have gone"() {
        given:
        card("one.yaml")
        card("two.yaml")
        def session = new MockHttpSession()
        controller.randomReviewGet(2, "", session)
        Files.delete(docs.resolve("config/flashcards/one.yaml"))
        Files.delete(docs.resolve("config/flashcards/two.yaml"))

        expect:
        controller.randomReviewGet(null, "", session).statusCode.value() == 200
        controller.randomReviewGet(null, "", new MockHttpSession()).statusCode.value() == 200
        controller.randomReviewGet(null, "", session).statusCode.value() == 200
        controller.randomReviewPost("one.yaml", 3, session).statusCode.value() == 302
        controller.randomReviewPost("one.yaml", 3, new MockHttpSession()).statusCode.value() == 302
        controller.randomReviewPost("one.yaml", -1, session).statusCode.value() == 400
        controller.randomReviewPost("one.yaml", 6, session).statusCode.value() == 400
        controller.reviewPost("one.yaml", -1, "").statusCode.value() == 400
    }

    def "new cards with the same question get their own files, inside and outside topics"() {
        when:
        2.times {
            controller.newCardPost("", "Same?", "yes")
            controller.newCardPost("topic", "Same?", "yes")
        }

        then:
        service.loadAllCards().size() == 4
        controller.summary().statusCode.value() == 200
        controller.reviewGet("").statusCode.value() == 200
        controller.reviewPost(service.loadAllCards()[0].relativePath, 5, "topic").headers.getFirst("Location") ==
                "/flashcards/review?topic=topic"
    }

    def "editing needs a real card and both texts"() {
        given:
        card("c.yaml", "nextReview: \"2999-01-01T00:00:00\"\nlastReviewed: \"2000-01-01T00:00:00\"\n")
        def path = service.encodePath("c.yaml")

        expect:
        controller.reviewGet("").body.contains("2999-01-01")
        controller.summary().statusCode.value() == 200
        controller.editCardGet(service.encodePath("gone.yaml")).statusCode.value() == 404
        controller.editCardPost(service.encodePath("gone.yaml"), "q", "a").statusCode.value() == 404
        controller.editCardPost("%%%", "q", "a").statusCode.value() == 400
        controller.editCardPost(path, " ", "a").body.contains("Question cannot be blank")
        controller.editCardPost(path, "q", " ").body.contains("Answer cannot be blank")
    }
}
