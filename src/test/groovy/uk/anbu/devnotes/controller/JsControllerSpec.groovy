package uk.anbu.devnotes.controller

import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import spock.lang.PendingFeature
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.module.JsFileFetcher
import uk.anbu.devnotes.service.ConfigService

import java.nio.file.Files
import java.nio.file.Path

class JsControllerSpec extends Specification {

    @TempDir
    Path tempDir

    Path docs
    Path secret
    JsController controller

    def setup() {
        docs = Files.createDirectory(tempDir.resolve("docs"))
        secret = Files.writeString(tempDir.resolve("secret.txt"), "secret")
        def config = Stub(ConfigService) { getDocsDirectory() >> docs.toString() }
        controller = new JsController(new JsFileFetcher(config))
        write("root.js", "root")
        write("notes/local.js", "local")
    }

    private void write(String name, String content) {
        def file = docs.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    private def fetch(String filename, String referer = null) {
        def request = new MockHttpServletRequest()
        if (referer != null) {
            request.addHeader("referer", referer)
        }
        controller.image(request, filename)
    }

    private static String text(def response) {
        response.body?.inputStream?.getText("UTF-8")
    }

    def "serves a script from the docs folder: #filename"() {
        when:
        def response = fetch(filename)

        then:
        response.statusCode == HttpStatus.OK
        response.headers.contentType.toString() == "text/javascript"
        text(response) == expected

        where:
        filename          | expected
        "root.js"         | "root"
        "/root.js"        | "root"
        "notes/local.js"  | "local"
        "./root.js"       | "root"
    }

    def "a ./ path is relative to the folder of the referring page"() {
        expect:
        text(fetch("./local.js", "http://localhost/markdown?edit=true&filename=notes/page.md")) == "local"
    }

    def "a ./ path ignores a referer without a file name"() {
        expect:
        text(fetch("./root.js", "http://localhost/markdown?edit=true")) == "root"
    }

    @PendingFeature(reason = "a referring page without a folder causes a server error")
    def "a ./ path works from a page in the root folder"() {
        expect:
        text(fetch("./root.js", "http://localhost/markdown?filename=page.md")) == "root"
    }

    def "a missing file or a folder is not found: #filename"() {
        expect:
        fetch(filename).statusCode == HttpStatus.NOT_FOUND

        where:
        filename << ["gone.js", "notes"]
    }

    def "a request without a filename is a server error"() {
        expect:
        fetch(null).statusCode == HttpStatus.INTERNAL_SERVER_ERROR
    }

    def "parent folder segments cannot leave the docs folder"() {
        expect:
        fetch("../secret.txt").statusCode == HttpStatus.NOT_FOUND
        fetch("notes/../../secret.txt").statusCode == HttpStatus.NOT_FOUND
    }

    @PendingFeature(reason = "an absolute path replaces the docs folder")
    def "an absolute path outside the docs folder is not served"() {
        expect:
        fetch(secret.toString().replace('\\', '/')).statusCode == HttpStatus.NOT_FOUND
    }

    @PendingFeature(reason = "the referring page's folder is used without being checked")
    def "a referer cannot move the lookup outside the docs folder"() {
        expect:
        fetch("./secret.txt", "http://localhost/markdown?filename=../page.md").statusCode == HttpStatus.NOT_FOUND
    }

    @spock.lang.Requires({ os.windows })
    @PendingFeature(reason = "only forward slashes are cleaned, but Windows also accepts backslashes")
    def "backslashes cannot leave the docs folder"() {
        expect:
        fetch("..\\secret.txt").statusCode == HttpStatus.NOT_FOUND
    }
}
