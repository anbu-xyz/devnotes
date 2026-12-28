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

/** Browser test: zooms and drags Mermaid diagrams, and takes screenshots into target/e2e-screenshots. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class MermaidZoomIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-e2e-mermaid")
    static final Path SHOTS = Path.of("target/e2e-screenshots")
    static final String DIAGRAM = '''graph LR
    A[Start of a long chain] --> B[Second step] --> C[Third step] --> D[Fourth step] --> E[End of the chain]
    click A "/tools"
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

    Page page
    List<String> errors = []

    def setupSpec() {
        playwright = Playwright.create()
        browser = playwright.chromium().launch()
        Files.writeString(DOCS.resolve("chain.mmd"), DIAGRAM)
        Files.writeString(DOCS.resolve("page.md"), "# Chains\n\n```mermaid\n${DIAGRAM}```\n\n```mermaid\ngraph TD\n    X --> Y\n```\n")
        Files.writeString(DOCS.resolve("deck.md"), "---\ntype: slides\n---\n\n# Chain\n\n```mermaid\n${DIAGRAM}```\n")
    }

    def cleanupSpec() {
        browser?.close()
        playwright?.close()
        DOCS.toFile().deleteDir()
    }

    def setup() {
        page = browser.newPage(new Browser.NewPageOptions().setBaseURL("http://localhost:${port}"))
        page.onPageError { errors << it }
    }

    def cleanup() {
        page.close()
    }

    private double widthOf(String selector) {
        page.locator(selector).first().boundingBox().width
    }

    private void click(String selector, int times) {
        times.times { page.locator(selector).first().click() }
    }

    private int scrollLeft(String selector) {
        page.locator(selector).first().evaluate("e => e.scrollLeft") as int
    }

    private void drag(String selector, int dx) {
        def box = page.locator(selector).first().boundingBox()
        def x = box.x + box.width / 2
        def y = box.y + box.height / 2
        page.mouse().move(x, y)
        page.mouse().down()
        page.mouse().move(x + dx, y, new com.microsoft.playwright.Mouse.MoveOptions().setSteps(5))
        page.mouse().up()
    }

    private void shot(String name) {
        page.screenshot(new Page.ScreenshotOptions().setPath(SHOTS.resolve("mermaid-${name}.png")))
    }

    def "a diagram in the playground zooms, drags and stays zoomed"() {
        given:
        page.navigate("/mermaid-playground")
        page.locator("#editor").fill(DIAGRAM)
        assertThat(page.locator("#preview .mz-frame")).containsText("Fourth step")
        def svg = "#preview .mermaid > svg"
        def area = "#preview .mz-scroll"
        def original = widthOf(svg)

        when:
        click("#preview .mz-in", 12)

        then: "400% is the limit"
        assertThat(page.locator("#preview .mz-in")).isDisabled()
        widthOf(svg) > original * 3
        widthOf(area) < widthOf(svg)
        shot("playground-zoomed") == null

        when: "the diagram is dragged to the left"
        def before = scrollLeft(area)
        drag(area, -200)

        then:
        scrollLeft(area) == before + 200

        when: "the source changes"
        def zoomed = widthOf(svg)
        page.locator("#editor").fill(DIAGRAM + "    E --> F[More]\n")
        assertThat(page.locator("#preview .mz-frame")).containsText("More")

        then:
        assertThat(page.locator("#preview .mz-in")).isDisabled()
        widthOf(svg) > zoomed * 0.9

        when: "it is shown full screen"
        page.locator("#fullscreenBtn").click()
        page.locator("#fsModal .mz-in").waitFor()
        shot("fullscreen")
        def full = widthOf("#fsModal .mermaid > svg")
        click("#fsModal .mz-in", 4)

        then:
        widthOf("#fsModal .mermaid > svg") > full * 1.5

        when:
        page.keyboard().press("Escape")
        assertThat(page.locator("#fsModal")).hasCount(0)
        click("#preview .mz-out", 15)

        then: "25% is the limit"
        assertThat(page.locator("#preview .mz-out")).isDisabled()
        widthOf(svg) < original / 2
        errors == []
    }

    def "diagrams in a page zoom on their own, and dragging does not follow links"() {
        given:
        page.navigate("/markdown?filename=page.md")
        assertThat(page.locator(".mz-frame")).hasCount(2)
        def first = ".mz-frame .mermaid > svg"
        def second = page.locator(".mz-frame .mermaid > svg").nth(1)
        def original = widthOf(first)
        def other = second.boundingBox().width
        shot("page")

        when:
        click(".mz-in", 8)

        then:
        Math.abs(widthOf(first) - original * 3) < 5
        second.boundingBox().width == other

        when: "a drag starts and ends on the diagram's link"
        def area = page.locator(".mz-scroll").first()
        area.evaluate("e => e.scrollLeft = 0")
        def link = page.locator(".mz-frame a").first().boundingBox()
        def x = link.x + link.width / 2
        def y = link.y + link.height / 2
        page.mouse().move(x, y)
        page.mouse().down()
        page.mouse().move(x - 40, y, new com.microsoft.playwright.Mouse.MoveOptions().setSteps(5))
        page.mouse().up()
        page.waitForTimeout(300)

        then:
        page.url().contains("page.md")
        scrollLeft(".mz-scroll") == 40

        when: "the theme changes"
        page.locator(".mermaid-theme-picker").selectOption("forest")
        page.waitForTimeout(500)

        then:
        assertThat(page.locator(".mz-frame")).hasCount(2)
        // themes differ in size, so compare with the drawing as it is now
        Math.abs(widthOf(first) - page.locator(first).first().evaluate("e => e.viewBox.baseVal.width") * 3) < 5

        when: "the link is clicked without dragging"
        area.evaluate("e => e.scrollLeft = 0")
        page.locator(".mz-frame a").first().click()

        then:
        page.waitForURL("**/tools")
        errors == []
    }

    def "a diagram file and a slide have the buttons too"() {
        when:
        page.navigate(url)
        def svg = ".mz-frame .mermaid > svg"
        page.locator(svg).waitFor()
        assert page.locator(".slide-deck").count() == (name == "slide" ? 1 : 0)
        def original = widthOf(svg)
        shot(name)
        click(".mz-in", 4)
        shot("${name}-zoomed")

        then:
        Math.abs(widthOf(svg) - original * 2) < 5
        errors == []

        where:
        name    | url
        "file"  | "/markdown?filename=chain.mmd"
        "slide" | "/markdown?filename=deck.md"
    }
}
