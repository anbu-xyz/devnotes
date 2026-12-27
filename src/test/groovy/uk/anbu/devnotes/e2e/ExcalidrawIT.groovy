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

/** Browser test: draws in the Excalidraw playground and views drawings in pages. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class ExcalidrawIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-e2e-excalidraw")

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

    Page page
    List<String> outsideRequests = []
    List<String> errors = []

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
        // the app's own stylesheets load one Google font: block it, so anything else outside is a failure
        def appFont = "https://fonts.googleapis.com/css2?family=Montserrat"
        page.route({ it.startsWith(appFont) }) { it.abort() }
        page.onRequest {
            def url = it.url()
            if (url.startsWith("http") && !url.startsWith("http://localhost:${port}/") && !url.startsWith(appFont)) {
                outsideRequests << url
            }
        }
        page.onPageError { errors << it }
    }

    def cleanup() {
        page.close()
    }

    private void drawRectangle() {
        page.locator(".excalidraw canvas.interactive").waitFor()
        page.locator("label:has([data-testid='toolbar-rectangle'])").click()
        page.mouse().move(400, 300)
        page.mouse().down()
        page.mouse().move(600, 450)
        page.mouse().up()
    }

    def "a drawing is saved, reopened, and shown in pages"() {
        when: "a rectangle and a label are drawn and saved"
        page.navigate("/excalidraw-playground")
        drawRectangle()
        page.locator("#status").getByText("Autosaved").waitFor()
        page.locator("#saveAsBtn").click()
        page.locator("#saveAsInput").fill("diagrams/box")
        page.locator("#saveAsConfirmBtn").click()

        then:
        assertThat(page.locator("#status")).hasText("Saved to diagrams/box.excalidraw")
        Files.readString(DOCS.resolve("diagrams/box.excalidraw")).contains('"rectangle"')

        when: "it is embedded by name and inline"
        Files.writeString(DOCS.resolve("page.md"), """# Drawings

```excalidraw
diagrams/box.excalidraw
```

```excalidraw
{"elements": [{"type": "text", "id": "t", "x": 0, "y": 0, "width": 140, "height": 25, "text": "hello inline", "fontSize": 20, "fontFamily": 5}]}
```
""")
        page.navigate("/markdown?filename=page.md")

        then: "both are drawn"
        assertThat(page.locator(".excalidraw-block svg")).hasCount(2)
        assertThat(page.locator(".excalidraw-block").nth(1)).containsText("hello inline")

        when: "the named drawing is edited"
        page.locator(".excalidraw-edit").first().click()

        then:
        assertThat(page.locator("#saveBtn")).isEnabled()
        page.url().contains("file=diagrams")

        and: "the editor is dark"
        assertThat(page.locator(".excalidraw.theme--dark")).hasCount(1)

        when: "light mode is chosen in the editor"
        page.locator(".excalidraw canvas.interactive").waitFor()
        page.keyboard().press("Alt+Shift+D")
        assertThat(page.locator(".excalidraw.theme--dark")).hasCount(0)
        page.navigate("/markdown?filename=page.md")

        then: "drawings follow that choice"
        assertThat(page.locator(".excalidraw-block svg")).hasCount(2)
        assertThat(page.locator(".excalidraw-block svg[filter]")).hasCount(0)

        when: "nothing has been chosen"
        page.evaluate("localStorage.removeItem('excalidrawTheme')")
        page.reload()

        then: "drawings are dark"
        assertThat(page.locator(".excalidraw-block svg[filter]")).hasCount(2)

        when: "the file is opened on its own"
        page.navigate("/markdown?filename=diagrams/box.excalidraw")

        then:
        assertThat(page.locator(".excalidraw-block svg")).hasCount(1)

        and: "everything came from the app"
        outsideRequests == []
        errors == []
    }
}
