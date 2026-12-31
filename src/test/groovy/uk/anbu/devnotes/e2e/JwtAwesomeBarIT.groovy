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

/** Browser test: the awesome bar opens the JWT parser ready to paste into, and no address gets the token. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class JwtAwesomeBarIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-jwt")
    // {"alg":"HS256"} . {"sub":"pasted-user"} . signature
    static final String TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJwYXN0ZWQtdXNlciJ9.c2ln"

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "a token pasted after typing jwt, or typed into the awesome bar, stays out of addresses"() {
        given:
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage()
        def addresses = []
        page.onRequest { addresses << it.url() }
        def base = "http://localhost:$port"
        def bar = page.locator(".awesome-bar-box input, .awesome-bar-try input")

        when:
        page.navigate("$base/")
        bar.fill("jwt")
        bar.press("Enter")
        page.waitForURL("$base/tools/jwt")
        assertThat(page.locator("#token")).isFocused()
        page.keyboard().insertText("Bearer $TOKEN")
        page.locator("button[type=submit]").click()

        then:
        assertThat(page.locator("#jwt-result")).containsText("pasted-user")
        page.url() == "$base/tools/jwt"

        when:
        page.navigate(base + start)
        bar.fill(typed)
        bar.press("Enter")
        page.waitForURL("$base/tools/jwt")

        then:
        assertThat(page.locator("#token")).hasValue("")
        addresses.every { !it.contains("eyJ") && !it.toLowerCase().contains("bearer") }

        cleanup:
        browser?.close()
        playwright?.close()

        where:
        start          | typed
        "/"            | TOKEN
        "/awesome-bar" | "Bearer opaque-token"
    }
}
