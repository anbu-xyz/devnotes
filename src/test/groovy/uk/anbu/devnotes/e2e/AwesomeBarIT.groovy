package uk.anbu.devnotes.e2e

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

/** Browser test: types commands into the toolbar box and edits them on the settings page. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class AwesomeBarIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-e2e-bar")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def "the toolbar box runs commands, and they can be changed"() {
        given:
        Files.writeString(DOCS.resolve("Instruments.md"), "# Instruments\n\nA violin is an instrument.\n")
        Files.writeString(DOCS.resolve("Other.md"), "# Other\n\nAnother instrument.\n")
        def playwright = Playwright.create()
        def page = playwright.chromium().launch().newPage()
        def home = "http://localhost:${port}/"
        def type = { String text ->
            page.navigate(home)
            page.locator(".awesome-bar-box input").fill(text)
            page.locator(".awesome-bar-box input").press("Enter")
        }

        when:
        type("instrument")

        then:
        assertThat(page.locator("body")).containsText("2 results found")

        when:
        type("todo tune the violin")

        then:
        page.url().endsWith("/markdown?filename=Todo.md")
        assertThat(page.locator("#markdownViewer")).containsText("tune the violin")

        when: "a keyword is changed on the settings page"
        page.navigate(home + "awesome-bar")
        page.locator("#commands input[name=keywords]").nth(1).fill("find")
        page.locator("text=Add command").click()
        page.locator("#commands input[name=keywords]").last().fill("tools")
        page.locator("#commands input[name=url]").last().fill("/tools?from=%s")
        page.locator("button:text('Save')").click()
        type("tools bar")

        then:
        page.url().endsWith("/tools?from=bar")

        when:
        type("find instru")

        then: "one match is opened straight away"
        page.url().endsWith("/markdown?filename=Instruments.md")

        cleanup:
        playwright?.close()
        DOCS.toFile().deleteDir()
    }
}
