package uk.anbu.devnotes.e2e

import com.microsoft.playwright.Browser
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

/** Browser test: the copy button of the code block dialog. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class CodeCopyIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-copy")
    static final String LONG_BLOCK = (1..200).collect { "echo '<line $it> & more'" }.join("\n")

    static {
        Files.writeString(DOCS.resolve("code.md"), "```bash\n$LONG_BLOCK\n```\n\n```java\nint second = 2;\n```\n")
    }

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "the faint button glows under the mouse and copies the whole block"() {
        given:
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def context = browser.newContext(
                new Browser.NewContextOptions().setPermissions(["clipboard-read", "clipboard-write"]))
        def page = context.newPage()
        def blocks = page.locator("#markdownViewer pre code")
        def button = page.locator("#modalCopy")
        def clipboard = { page.evaluate("() => navigator.clipboard.readText()").replace("\r\n", "\n") }

        when:
        page.navigate("http://localhost:$port/markdown?filename=code.md")
        blocks.first().click()

        then:
        assertThat(button).hasCSS("opacity", "0.35")
        assertThat(button).hasCSS("box-shadow", "none")

        when:
        button.hover()

        then:
        assertThat(button).hasCSS("opacity", "1")
        assertThat(button).not().hasCSS("box-shadow", "none")

        when:
        button.click()

        then:
        assertThat(button.locator("i.fa-check")).isVisible()
        clipboard() == LONG_BLOCK
        assertThat(page.locator("#codeModal")).isVisible()
        assertThat(button.locator("i.fa-copy")).isVisible()

        when:
        page.keyboard().press("Escape")
        blocks.nth(1).click()
        button.click()

        then:
        assertThat(button.locator("i.fa-check")).isVisible()
        clipboard() == "int second = 2;"

        when: "the clipboard is refused"
        page.evaluate("() => navigator.clipboard.writeText = () => Promise.reject(new Error('refused'))")
        button.click()

        then:
        assertThat(page.locator("#modalCopyMessage")).hasText("Could not copy")

        when: "the page has no copy button, as one served by an app not yet restarted"
        page.evaluate("() => { document.getElementById('modalCopy').remove(); setupCodeBlockModals() }")

        then: "setting up does not stop there"
        noExceptionThrown()

        cleanup:
        browser?.close()
        playwright?.close()
    }
}
