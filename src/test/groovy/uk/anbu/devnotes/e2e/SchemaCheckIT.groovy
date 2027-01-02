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
import java.sql.DriverManager

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/** Browser test: tables are checked against a datasource picked from those of the same type. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class SchemaCheckIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-schema-check")
    static final String DEV = "jdbc:h2:mem:checkdev;DB_CLOSE_DELAY=-1"
    static final String UAT = "jdbc:h2:mem:checkuat;DB_CLOSE_DELAY=-1"

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        Files.createDirectories(DOCS.resolve("config"))
        Files.writeString(DOCS.resolve("config/datasource.yaml"), [dev: DEV, uat: UAT].collect { name, url ->
            "inst-$name:\n  url: \"$url\"\n  username: sa\n  password: \"\"\n  type: instrument\n"
        }.join())
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    private static String block(String table) {
        "```database-metadata\ntable:\n  name: $table\n  datasource: inst-dev\ncolumns:\n" +
                "  id:\n    h2-type: INTEGER\n```\n"
    }

    def "one table and then all tables are checked against a chosen datasource"() {
        given:
        def dev = DriverManager.getConnection(DEV, "sa", "")
        def uat = DriverManager.getConnection(UAT, "sa", "")
        [dev, uat].each { it.createStatement().execute("CREATE TABLE instrument (id INT)") }
        dev.createStatement().execute("CREATE TABLE venue (id INT)")
        Files.writeString(DOCS.resolve("schema.md"), "# Tables\n\n" + block("instrument") + "\n" + block("venue"))
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage()
        def errors = []
        page.onPageError { errors << it }
        page.setViewportSize(1280, 900)
        page.navigate("http://localhost:$port/markdown?filename=schema.md")
        def venue = page.locator(".database-metadata-block").nth(1)

        when:
        venue.locator("button:has-text('Check against DB')").click()
        venue.locator("button[value='inst-uat']").click()

        then:
        assertThat(venue.locator(".db-meta-diff-output")).containsText("not found in datasource 'inst-uat'")

        when: "another is picked from the same list"
        venue.locator("button[value='inst-dev']").click()

        then:
        assertThat(venue.locator(".db-meta-diff-output")).containsText("1 column(s) match")

        when:
        page.locator("button:has-text('Check all tables')").click()
        page.locator("select[aria-label='Datasource for type instrument']").selectOption("inst-uat")
        page.locator(".db-meta-check-all button:has-text('Compare')").click()

        then:
        assertThat(page.locator(".db-meta-check-all-summary"))
                .hasText("1 match, 0 differ, 1 missing, 0 could not be checked")
        assertThat(page.locator(".database-metadata-block").first()).containsText("datasource 'inst-uat'")
        assertThat(venue).containsText("not found in datasource 'inst-uat'")
        errors.empty

        cleanup:
        page?.screenshot(new Page.ScreenshotOptions().setFullPage(true)
                .setPath(Path.of("target/e2e-screenshots/schema-check.png")))
        browser?.close()
        playwright?.close()
        dev?.close()
        uat?.close()
    }
}
