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

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path

/** Browser test: saves a slide deck as PDF, and leaves the PDF and screenshots in target/e2e-screenshots. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class SlidesPdfIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-e2e-pdf")
    static final Path SHOTS = Path.of("target/e2e-screenshots")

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

    def setupSpec() {
        playwright = Playwright.create()
        browser = playwright.chromium().launch()
        def code = (1..60).collect { "line number ${it} of a long listing" }.join("\n")
        def table = "|" + (1..12).collect { " column heading ${it} |" }.join() + "\n|" + "---|" * 12 + "\n|" +
                (1..12).collect { " unbroken_value_number_${it} |" }.join()
        Files.writeString(DOCS.resolve("deck.md"), """---
type: slides
title: Quarterly review
theme: light
paginate: true
---

# Welcome

A first slide with [red]red text[/red].

note:
only for the speaker

---

## Flow

```mermaid
graph TD
    A[Start] --> B[Second] --> C[Third] --> D[Fourth] --> E[Fifth] --> F[Sixth] --> G[End]
```

---

## Sketch

```excalidraw
{"type":"excalidraw","version":2,"elements":[{"type":"rectangle","id":"a","x":0,"y":0,"width":300,"height":150,"strokeColor":"#1e1e1e","backgroundColor":"#a5d8ff","fillStyle":"solid","strokeWidth":2,"roughness":1,"opacity":100,"angle":0,"seed":1,"version":1,"versionNonce":1,"isDeleted":false,"groupIds":[],"boundElements":null}],"appState":{},"files":{}}
```

---

## Listing

```
${code}
```

---

## Wide table

${table}
""")
    }

    def cleanupSpec() {
        browser?.close()
        playwright?.close()
        DOCS.toFile().deleteDir()
    }

    def "a deck is saved as one page per slide with everything on its page"() {
        given:
        def errors = []
        def page = browser.newPage(new Browser.NewPageOptions().setBaseURL("http://localhost:${port}"))
        page.onPageError { errors << it }
        page.navigate("/markdown?filename=deck.md")
        page.locator("#exportPdf").waitFor()
        page.evaluate("() => window.SlidesPrint.ready()")

        when:
        page.evaluate("() => window.SlidesPrint.prepare()")
        Files.createDirectories(SHOTS)
        // how far each slide's content reaches beyond its page, in pixels
        def overflow = page.evaluate("""() => [...document.querySelectorAll('.slide')].map(slide => {
            const page = slide.getBoundingClientRect()
            return Math.max(0, ...[...slide.querySelectorAll('.slide-content, pre, table, svg')].map(el => {
                const box = el.getBoundingClientRect()
                if (!box.width || !box.height) return 0
                return Math.round(Math.max(box.bottom - page.bottom, box.right - page.right, page.top - box.top))
            }))
        })""")
        page.locator(".slide").all().eachWithIndex { slide, i ->
            slide.screenshot(new com.microsoft.playwright.Locator.ScreenshotOptions()
                    .setPath(SHOTS.resolve("pdf-slide-${i + 1}.png")))
        }
        def pdf = page.pdf(new Page.PdfOptions().setPreferCSSPageSize(true)
                .setPath(SHOTS.resolve("deck.pdf")))
        def pages = (new String(pdf, StandardCharsets.ISO_8859_1) =~ /\/Type\s*\/Page\b/).count

        then:
        pages == 5
        overflow.every { it <= 0 }
        !page.locator("code.language-hidden-excalidraw").isVisible()
        !page.getByText("only for the speaker").isVisible()
        errors == []

        when: "printing is over"
        page.evaluate("() => window.SlidesPrint.restore()")

        then: "the deck is back to one slide at a time"
        page.locator(".slide:visible").count() == 1
        page.locator(".slide-navigation").isVisible()

        cleanup:
        page.close()
    }
}
