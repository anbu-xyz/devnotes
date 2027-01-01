package uk.anbu.devnotes.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.Shared
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

import java.nio.file.Files
import java.nio.file.Path

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/** Browser test: edits data and groovy blocks repeatedly without reloading the page. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class BlockEditIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-e2e-edit")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        Files.createDirectories(DOCS.resolve("config"))
        Files.writeString(DOCS.resolve("config/datasource.yaml"),
                "db:\n  url: \"jdbc:h2:mem:blockedit\"\n  username: sa\n  password: \"\"\n")
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    @Shared
    Playwright playwright
    @Shared
    Browser browser

    Page page

    def setupSpec() {
        playwright = Playwright.create()
        browser = playwright.chromium().launch()
    }

    def cleanupSpec() {
        browser?.close()
        playwright?.close()
        DOCS.toFile().deleteDir()
    }

    def setup() {
        page = browser.newPage(new Browser.NewPageOptions().setBaseURL("http://localhost:${port}"))
    }

    def cleanup() {
        page?.close()
    }

    private String openEditor(String block) {
        page.locator(".$block-more-btn").click()
        page.locator(".$block-menu a[data-action=edit]").click()
        def editor = page.locator("#block-editor-cm-mount .cm-content")
        editor.waitFor()
        editor.innerText().trim()
    }

    private void save(String content) {
        page.locator("#block-editor-cm-mount .cm-content").click()
        page.keyboard().press("Control+A")
        page.keyboard().insertText(content)
        page.locator("#block-editor-save-btn").click()
        assertThat(page.locator("#block-editor-dialog")).isHidden()
    }

    def "a data block with an invalid query can be edited again and fixed"() {
        given:
        def valid = "source: db\nquery: SELECT 'first' AS answer, 1 AS id"
        def invalid = "source: db\nquery: SELEC oops"
        def fixed = "source: db\nquery: SELECT 'fixed' AS answer, 2 AS id"
        Files.writeString(DOCS.resolve("data.md"), "# Data\n\n```data\n$valid\n```\n")
        page.navigate("/markdown?filename=data.md")

        when: "an invalid query is saved"
        assert openEditor("data-block") == valid
        save(invalid)

        then:
        assertThat(page.locator(".data-block-sql-error")).isVisible()

        and: "the editor shows what was just saved, not the original"
        openEditor("data-block") == invalid

        when:
        save(fixed)

        then:
        assertThat(page.locator(".data-block td").first()).hasText("fixed")
        openEditor("data-block") == fixed
        Files.readString(DOCS.resolve("data.md")).contains("SELECT 'fixed'")
    }

    def "a data block on a page opened with URL parameters can be refreshed and edited"() {
        given:
        def query = "source: db\nquery: SELECT CAST(:word AS VARCHAR) AS answer"
        Files.writeString(DOCS.resolve("params.md"), "# Params\n\n```data\n$query\n```\n")
        page.navigate("/markdown?filename=params.md&word=hello")

        when:
        page.locator(".data-block-more-btn").click()
        def refreshed = page.waitForResponse({ it.url().contains("/datablock/fragment") }) {
            page.locator(".data-block-menu a[data-action=refresh]").click()
        }

        then:
        refreshed.status() == 200

        when:
        openEditor("data-block")
        save(query + " -- edited")

        then:
        assertThat(page.locator(".data-block td").first()).hasText("hello")
        Files.readString(DOCS.resolve("params.md")).contains("-- edited")
    }

    def "a page on another origin cannot run a script"() {
        given: "a page served from a different origin than the one it posts to"
        page.navigate("http://127.0.0.1:${port}/tools")

        when:
        def response = page.waitForResponse({ it.url().contains("/groovyToText") }) {
            page.evaluate("""() => {
                const form = document.createElement("form");
                form.method = "post";
                form.enctype = "text/plain";
                form.action = "http://localhost:${port}/groovyToText";
                document.body.appendChild(form);
                form.submit();
            }""")
        }

        then:
        response.status() == 403
    }

    def "the quick help is beside data blocks only, and stays hidden once hidden"() {
        given:
        Files.writeString(DOCS.resolve("help.md"),
                "```data\nsource: db\nquery: SELECT 1 AS id, 2 AS other\n```\n\n```groovy-exec\nprintln 'x'\n```\n")
        page.setViewportSize(1280, 800)
        page.navigate("/markdown?filename=help.md")
        def help = page.locator("#block-editor-help")
        def toggle = page.locator("#block-editor-help-btn")

        when:
        openEditor("data-block")

        then: "it is to the right of the editor, which still has the focus"
        assertThat(help).isVisible()
        help.boundingBox().x >= page.locator("#block-editor-cm-mount").boundingBox().x +
                page.locator("#block-editor-cm-mount").boundingBox().width - 1
        page.evaluate("() => document.getElementById('block-editor-cm-mount').contains(document.activeElement)")

        and: "the currency symbols arrive as written"
        assertThat(help).containsText('$ \u00a3 \u20ac')

        when:
        page.screenshot(new Page.ScreenshotOptions().setPath(Path.of("target/e2e-screenshots/block-editor-help.png")))
        toggle.click()

        then:
        assertThat(help).isHidden()
        assertThat(toggle).hasText("Show help")

        when:
        page.locator("#block-editor-cancel-btn").click()
        openEditor("data-block")

        then:
        assertThat(help).isHidden()

        when:
        toggle.click()

        then:
        assertThat(help).isVisible()

        when:
        page.locator("#block-editor-cancel-btn").click()
        openEditor("groovy-block")

        then:
        assertThat(help).isHidden()
        assertThat(toggle).isHidden()
    }

    def "a groovy block shows the saved script when edited again"() {
        given:
        Files.writeString(DOCS.resolve("groovy.md"), "# Groovy\n\n```groovy-exec\nprintln 'one'\n```\n")
        page.navigate("/markdown?filename=groovy.md")

        when:
        assert openEditor("groovy-block") == "println 'one'"
        save("println 'two'")

        then:
        openEditor("groovy-block") == "println 'two'"

        when:
        save("println 'three'")

        then:
        openEditor("groovy-block") == "println 'three'"
    }

    def "editing the second of two identical blocks leaves the first alone"() {
        given:
        def query = "source: db\nquery: SELECT 'same' AS answer, 1 AS id"
        def changed = "source: db\nquery: SELECT 'other' AS answer, 2 AS id"
        Files.writeString(DOCS.resolve("twins.md"), "```data\n$query\n```\n\n- again:\n\n  ```data\n" +
                query.readLines().collect { "  $it" }.join("\n") + "\n  ```\n")
        page.navigate("/markdown?filename=twins.md")

        when:
        page.locator(".data-block-more-btn").nth(1).click()
        page.locator(".data-block-menu a[data-action=edit]").nth(1).click()
        page.locator("#block-editor-cm-mount .cm-content").waitFor()
        save(changed)

        then:
        assertThat(page.locator(".data-block td").nth(2)).hasText("other")
        Files.readString(DOCS.resolve("twins.md")).startsWith("```data\n$query\n```\n")
        Files.readString(DOCS.resolve("twins.md")).contains("  query: SELECT 'other' AS answer, 2 AS id\n  ```")
    }
}
