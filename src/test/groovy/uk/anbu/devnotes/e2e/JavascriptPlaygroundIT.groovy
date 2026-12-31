package uk.anbu.devnotes.e2e

import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Playwright
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.IgnoreIf
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication
import uk.anbu.devnotes.module.NodeRunner

import java.nio.file.Files
import java.nio.file.Path

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/** Browser test: types a script in the JavaScript playground and runs it. */
@IgnoreIf({ new NodeRunner().installation().isEmpty() })
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class JavascriptPlaygroundIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-js")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "a typed script runs only when asked to"() {
        given:
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage()
        page.navigate("http://localhost:$port/javascript-playground")

        when:
        page.locator("#editor").fill("console.log(6 * 7)")
        assertThat(page.locator("#saveStatus")).hasText("Autosaved")

        then:
        page.locator("#preview").innerText() == ""

        when:
        page.locator("#editor").press("Control+Enter")

        then:
        assertThat(page.locator("#preview pre")).hasText("42")

        cleanup:
        browser?.close()
        playwright?.close()
    }
}
