package uk.anbu.devnotes.e2e

import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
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

/** Browser test: the recent files page opens with the last result and then brings itself up to date. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class RecentFilesIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-recent")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "a file added outside the app appears once the page has checked"() {
        given:
        Files.writeString(DOCS.resolve("first.md"), "# one")
        Files.writeString(DOCS.resolve("second.md"), "# two")
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage()
        // a fresh scan, so that there is a kept result without the file added next
        page.navigate("http://localhost:$port/recent?json=true")
        Files.writeString(DOCS.resolve("added later.md"), "# three")

        when:
        page.navigate("http://localhost:$port/recent")

        then:
        assertThat(page.locator("#recent-changed a")).hasCount(3)
        assertThat(page.locator("#recent-status")).hasCount(0)

        when:
        page.locator("#recent-changed a", new Page.LocatorOptions().setHasText("added later.md")).click()

        then:
        assertThat(page.locator("h1")).hasText("three")

        when: "the page just read is opened from the viewed column"
        page.navigate("http://localhost:$port/recent")
        page.locator("#recent-viewed a", new Page.LocatorOptions().setHasText("added later.md")).click()

        then:
        assertThat(page.locator("h1")).hasText("three")

        cleanup:
        browser?.close()
        playwright?.close()
    }
}
