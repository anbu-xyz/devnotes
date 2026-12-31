package uk.anbu.devnotes.e2e

import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Browser
import com.microsoft.playwright.Playwright
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/** Browser test: resized images on a doc page can be seen at their original size, and slides have no button. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class ImageSizeIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-images")

    static {
        image("small.png", 400, 300)
        image("wide.png", 3000, 900)
        Files.writeString(DOCS.resolve("images.md"), """\
# Images

![set](small.png){width=200}

![wide](wide.png)

![original](small.png)

![percent](small.png){width=50%}

[![linked](small.png){width=150}](other.md)
""")
        Files.writeString(DOCS.resolve("deck.md"), """\
---
type: slides
---
# Slide

![set](small.png){width=200}
""")
    }

    static void image(String name, int width, int height) {
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", DOCS.resolve(name).toFile())
    }

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "a resized image can be opened at its original size, except on slides"() {
        given:
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage(new Browser.NewPageOptions().setViewportSize(1000, 700))
        def address = "http://localhost:$port/markdown?filename=images.md"
        def button = { String alt -> page.locator(".sized-image:has(img[alt='$alt']) .image-more-btn") }
        def view = page.locator(".image-view-original:visible")
        def overlay = page.locator("dialog.image-original")
        def full = page.locator("dialog.image-original img")

        when:
        page.navigate(address)

        then: "the button is not seen until the mouse is over the image"
        assertThat(page.locator(".sized-image:has(img[alt='set']) .image-controls")).hasCSS("opacity", "0")

        and: "only images shown at another size have it"
        ["set", "wide", "percent", "linked"].each { assertThat(button(it)).isVisible() }
        assertThat(button("original")).isHidden()
        def shown = { String alt -> page.locator("img[alt='$alt']").boundingBox().width }
        shown("wide") < 1000
        shown("percent") > 400

        and: "it sits at the top right of the image"
        def image = page.locator("img[alt='set']").boundingBox()
        def corner = button("set").boundingBox()
        corner.x > image.x + image.width / 2
        corner.x + corner.width <= image.x + image.width
        corner.y < image.y + 20

        when:
        page.locator("img[alt='set']").hover()

        then:
        assertThat(page.locator(".sized-image:has(img[alt='set']) .image-controls")).hasCSS("opacity", "1")

        when: "the mouse leaves with the menu open"
        button("set").click()
        page.mouse().move(900, 5)

        then:
        assertThat(view).hasCount(0)
        assertThat(page.locator(".sized-image:has(img[alt='set']) .image-controls")).hasCSS("opacity", "0")

        when:
        page.locator("img[alt='set']").hover()
        button("set").click()
        view.click()

        then:
        assertThat(overlay).isVisible()
        full.boundingBox().width == 400d

        when:
        page.keyboard().press("Escape")

        then:
        assertThat(overlay).hasCount(0)

        when: "an image larger than the window is dragged"
        page.locator("img[alt='wide']").hover()
        button("wide").click()
        view.click()
        def box = full.boundingBox()
        page.mouse().move(500, 350)
        page.mouse().down()
        page.mouse().move(200, 250)
        page.mouse().up()

        then:
        box.width == 3000d
        full.boundingBox().x < box.x
        full.boundingBox().y < box.y
        assertThat(overlay).isVisible()

        when:
        page.mouse().click(2, 2)

        then:
        assertThat(overlay).hasCount(0)

        when: "the button of a linked image"
        page.locator("img[alt='linked']").hover()
        button("linked").click()
        view.click()

        then:
        assertThat(overlay).isVisible()
        page.url() == address

        when:
        page.locator(".image-original-close").click()

        then:
        assertThat(overlay).hasCount(0)

        when: "the window is wide enough for the large image"
        page.setViewportSize(3400, 1200)

        then:
        assertThat(button("wide")).isHidden()

        when:
        page.navigate("http://localhost:$port/markdown?filename=deck.md")
        page.waitForFunction("() => { const i = document.querySelector('img[alt=set]'); return i && i.complete }")

        then:
        page.locator(".image-more-btn").count() == 0

        cleanup:
        browser?.close()
        playwright?.close()
    }
}
