package uk.anbu.devnotes.controller

import org.springframework.mock.web.MockMultipartFile
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.TestTemplates
import uk.anbu.devnotes.service.ConfigService

import java.nio.file.Files
import java.nio.file.Path

class DirectoryListingFailureSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    def controller = new DirectoryListingController(config, TestTemplates.ENGINE)

    def "file operations that cannot be done are reported"() {
        given: "a file where a folder would be needed"
        Files.writeString(docs.resolve("f"), "x")

        expect:
        controller.createSubdirectory("f", "sub").statusCode.value() == 500
        controller.createMarkdown(".", "f").statusCode.value() == 500
        controller.renameEntry(".", "gone", "new").statusCode.value() == 500
        controller.copyFileEntry(".", "gone", "new").statusCode.value() == 500
        controller.deleteEntry(".", "gone").statusCode.value() == 500
        controller.uploadFile(new MockMultipartFile("file", "a.txt", null, "x".bytes), "f").statusCode.value() == 500
    }

    def "an upload needs a file, and makes its folder"() {
        expect:
        controller.uploadFile(null, ".").statusCode.value() == 400
        controller.uploadFile(new MockMultipartFile("file", new byte[0]), ".").statusCode.value() == 400
        controller.uploadFile(new MockMultipartFile("file", "a.txt", null, "x".bytes), "new").statusCode.value() == 200
        Files.exists(docs.resolve("new/a.txt"))
    }

    def "listings cope with leading slashes, sub folders and missing folders"() {
        given:
        Files.createDirectories(docs.resolve("a/b"))
        Files.writeString(docs.resolve("a/noextension"), "x")
        Files.writeString(docs.resolve("a/x.1.output"), "x")
        Files.writeString(docs.resolve("plain"), "x")

        expect:
        controller.renderDirectoryContents("/a").body.contains("noextension")
        !controller.renderDirectoryContents("a\\b").body.contains("x.1.output")
        !controller.renderDirectoryContents("a").body.contains("x.1.output")
        controller.renderDirectoryContents("plain").statusCode.value() == 404
        controller.renderDirectoryContents("gone").statusCode.value() == 404
    }
}
