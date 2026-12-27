package uk.anbu.devnotes.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserContext
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.Response
import com.microsoft.playwright.Tracing
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.Shared
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/**
 * Browser test: creates a wiki page through the UI, saves it and checks how it renders.
 * Run with: mvn verify -Pe2e "-Djacoco.skip=true" (add -Dplaywright.headed=true to watch).
 */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class WikiPageIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-e2e")

    static final String PAGE_CONTENT = '''\
# Playwright Wiki Page

This page has **bold words** in it.

- first item
- second item

| Name  | Value |
|-------|-------|
| alpha | 1     |

```java
int answer = 42;
```

[Back to home](index.md)
'''

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    @Shared
    Playwright playwright
    @Shared
    Browser browser

    BrowserContext context
    Page page

    def setupSpec() {
        Files.writeString(DOCS.resolve("index.md"), "# Home\n\n[My page](e2e/my-page.md)\n")
        playwright = Playwright.create()
        browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
    }

    def cleanupSpec() {
        browser?.close()
        playwright?.close()
        DOCS.toFile().deleteDir()
    }

    def setup() {
        context = browser.newContext(new Browser.NewContextOptions().setBaseURL("http://localhost:${port}"))
        context.tracing().start(new Tracing.StartOptions().setScreenshots(true).setSnapshots(true))
        page = context.newPage()
    }

    def cleanup() {
        // Always written, so a failed run can be inspected with the Playwright trace viewer
        def output = Paths.get("target", "playwright")
        Files.createDirectories(output)
        page?.screenshot(new Page.ScreenshotOptions().setPath(output.resolve("wiki-page-final.png")).setFullPage(true))
        context?.tracing()?.stop(new Tracing.StopOptions().setPath(output.resolve("wiki-page-trace.zip")))
        context?.close()
    }

    def "a page created and saved in the browser is rendered correctly when revisited"() {
        given: "the home page links to a page that does not exist yet"
        page.navigate("/markdown?filename=index.md")

        when: "the link is followed and the file is created"
        page.locator("#markdownViewer a:has-text('My page')").click()
        assertThat(page.locator("h1")).hasText("File Not Found")
        page.locator("text=Yes, create the file").click()

        and: "the editor is opened and the content entered"
        page.locator("#editButton").click()
        page.locator("#codeMirrorEditor .cm-content").click()
        page.keyboard().insertText(PAGE_CONTENT)

        and: "the page is saved"
        Response saved = page.waitForResponse({ Response r -> r.url().contains("/saveMarkdown") }) {
            page.locator("#saveButton").click()
        }

        then:
        saved.status() == 200
        Files.readString(DOCS.resolve("e2e/my-page.md")).replace("\r\n", "\n") == PAGE_CONTENT

        when: "the user goes home and comes back"
        page.navigate("/markdown?filename=index.md")
        assertThat(page.locator("#markdownViewer h1")).containsText("Home")
        page.locator("#markdownViewer a:has-text('My page')").click()

        then: "the markdown is rendered"
        def viewer = page.locator("#markdownViewer")
        assertThat(viewer.locator("h1")).containsText("Playwright Wiki Page")
        assertThat(viewer.locator("strong")).hasText("bold words")
        assertThat(viewer.locator("ul > li")).hasText(["first item", "second item"] as String[])
        assertThat(viewer.locator("table th")).hasText(["Name", "Value"] as String[])
        assertThat(viewer.locator("table td")).hasText(["alpha", "1"] as String[])
        assertThat(viewer.locator("pre code.language-java")).containsText("int answer = 42;")

        when: "the link on the new page is followed"
        page.screenshot(new Page.ScreenshotOptions()
                .setPath(Paths.get("target", "playwright", "wiki-page-rendered.png")).setFullPage(true))
        viewer.locator("a:has-text('Back to home')").click()

        then:
        assertThat(page.locator("#markdownViewer h1")).containsText("Home")
    }
}
