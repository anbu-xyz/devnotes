package uk.anbu.devnotes.e2e

import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Playwright
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

import java.nio.file.Files
import java.nio.file.Path

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/** Browser test: the two Base64 boxes follow each other, and the awesome bar fills them. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class Base64IT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-base64")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "typing in either box fills the other, and b64 and b64d open the page filled in"() {
        given:
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage()
        def base = "http://localhost:$port"
        page.navigate("$base/base64")
        def text = page.locator("#plainText")
        def encoded = page.locator("#encodedText")
        def error = page.locator("#base64-error")

        when:
        text.pressSequentially("héllo 😀")

        then:
        assertThat(encoded).hasValue("héllo 😀".getBytes("UTF-8").encodeBase64().toString())

        when: "URL-safe, unpadded and broken over lines"
        encoded.fill("Pz8_\nPg")

        then:
        assertThat(text).hasValue("???>")

        when:
        encoded.fill("not base64!")

        then:
        assertThat(error).hasText("This is not valid Base64.")
        assertThat(text).hasValue("")

        when:
        encoded.fill("/w==")

        then:
        assertThat(error).hasText("The decoded bytes are not text.")

        when:
        page.navigate("$base/go?q=b64%20a%2Bb%20%26%20c")

        then:
        assertThat(text).hasValue("a+b & c")
        assertThat(encoded).hasValue("a+b & c".bytes.encodeBase64().toString())

        when:
        page.navigate("$base/go?q=b64d%20aGVsbG8%3D")

        then:
        assertThat(text).hasValue("hello")
        assertThat(encoded).hasValue("aGVsbG8=")

        cleanup:
        browser?.close()
        playwright?.close()
    }
}
