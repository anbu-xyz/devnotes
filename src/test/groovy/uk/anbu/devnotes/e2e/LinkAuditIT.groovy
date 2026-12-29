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

/** Browser test: a broken link is pointed at the right page after a confirmation. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class LinkAuditIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-links")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "a suggested page fixes a broken link"() {
        given:
        Files.writeString(DOCS.resolve("recipes.md"), "# Recipes")
        Files.writeString(DOCS.resolve("home.md"), "see [[recipies]]")
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage()
        def asked = []
        page.onDialog { asked << it.message(); it.accept() }
        page.navigate("http://localhost:$port/tools/link-audit")

        when:
        page.locator("#broken-links button[data-target='recipes.md']").click()

        then:
        assertThat(page.locator("#broken-links")).hasCount(0)
        asked.first().contains("[[recipes]]")
        Files.readString(DOCS.resolve("home.md")) == "see [[recipes]]"

        cleanup:
        browser?.close()
        playwright?.close()
    }
}
