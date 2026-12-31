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

/** Browser test: the API explorer runs a read at once, and a change only once it is confirmed. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class ApiExplorerIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-api")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    def "a read runs at once and a change asks first"() {
        given:
        def playwright = Playwright.create()
        def browser = playwright.chromium().launch(
                new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))
        def page = browser.newPage()
        def asked = []
        def confirm = false
        page.onDialog {
            asked << it.message()
            confirm ? it.accept() : it.dismiss()
        }
        def outside = []
        page.onRequest { if (!it.url().startsWith("http://localhost:$port/") && !it.url().startsWith("data:")) outside << it.url() }
        def open = { String id ->
            def operation = page.locator(".opblock[id\$='-$id']")
            operation.locator(".opblock-summary").first().click()
            operation.locator(".try-out__btn").click()
            operation
        }
        def status = { operation -> operation.locator(".live-responses-table tbody .response-col_status").first() }
        def todos = DOCS.resolve("Todo.md")

        when:
        page.navigate("http://localhost:$port/tools/api")
        assertThat(page.locator("#api-explorer .swagger-ui").first()).hasCSS("background-color", "rgb(28, 32, 34)")
        def list = open("listTodos")
        list.locator("button.execute").click()

        then:
        assertThat(status(list)).containsText("200")
        asked == []

        when: "a change is cancelled"
        def create = open("createTodo")
        create.locator("button.execute").click()

        then:
        assertThat(create.locator(".responses-wrapper")).containsText("Cancelled, nothing was sent")
        asked.size() == 1
        asked[0].contains("POST /api/v1/todos")
        !Files.exists(todos)

        when: "and then confirmed"
        confirm = true
        create.locator("button.execute").click()

        then:
        assertThat(status(create)).containsText("201")
        asked.size() == 2
        Files.readString(todos).contains("Renew the TLS certificate")
        outside == []

        cleanup:
        browser?.close()
        playwright?.close()
    }
}
