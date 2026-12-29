package uk.anbu.devnotes.controller

import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigService

import java.nio.file.Files
import java.nio.file.Path

class SmallBranchesSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }

    def "an image is sent with its type, or reported missing"() {
        given:
        Files.write(docs.resolve("a.png"), [1, 2] as byte[])
        def controller = new ImageController(config)

        expect:
        controller.image(null, "a.png").headers.contentType.toString() == "image/png"
        controller.image(null, "b.png").statusCode.value() == 404
        controller.image(null, "../a.png").statusCode.value() >= 400
    }

    def "#extension is an image"() {
        expect:
        ImageController.isImage(extension)

        where:
        extension << ["png", "jpg", "jpeg", "gif", "svg", "bmp", "webp", "tiff", "tif", "ico"]
    }

    def "a REST block refresh that cannot be served says why: #body"() {
        given:
        Files.writeString(docs.resolve("a.md"), "text\n\n```java\nx\n```\n\n```\ny\n```\n\n```rest\n[x\n```\n")

        expect:
        new RestBlockRefreshController(config).renderFragment(body).statusCode.value() == status

        where:
        body                                          || status
        [:]                                           || 400
        [markdownFile: " ", restblockId: "x"]         || 400
        [markdownFile: "a.md"]                        || 400
        [markdownFile: "a.md", restblockId: " "]      || 400
        [markdownFile: "gone.md", restblockId: "x"]   || 400
        [markdownFile: ".", restblockId: "x"]         || 400
        [markdownFile: "a.md", restblockId: "x"]      || 404
        [markdownFile: "../a.md", restblockId: "x"]   || 500
    }
}
