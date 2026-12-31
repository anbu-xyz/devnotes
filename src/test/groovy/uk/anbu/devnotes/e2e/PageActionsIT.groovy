package uk.anbu.devnotes.e2e

import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification
import uk.anbu.devnotes.DevnotesApplication

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/** Browser tests: the buttons and scripts of the folder, config, scheduler, pomodoro and flashcard pages. */
@SpringBootTest(classes = DevnotesApplication,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.ssl.enabled=false")
class PageActionsIT extends Specification {

    static final Path DOCS = Files.createTempDirectory("devnotes-actions")

    @DynamicPropertySource
    static void docsDirectory(DynamicPropertyRegistry registry) {
        Files.createDirectories(DOCS.resolve("config"))
        Files.writeString(DOCS.resolve("config/datasource.yaml"),
                "local-db:\n  url: \"jdbc:h2:mem:actions;DB_CLOSE_DELAY=-1\"\n  username: sa\n  password: \"\"\n")
        registry.add("devnotes.docsDirectory") { DOCS.toString() }
    }

    @LocalServerPort
    int port

    @Shared @AutoCleanup
    Playwright playwright = Playwright.create()

    @Shared @AutoCleanup
    Browser browser = playwright.chromium().launch(
            new BrowserType.LaunchOptions().setHeadless(!Boolean.getBoolean("playwright.headed")))

    Page tab
    List<String> asked = []
    List<String> answers = []
    List<String> errors = []

    def setup() {
        tab = browser.newPage()
        tab.onPageError { errors << it }
        tab.onDialog {
            asked << it.message()
            answers ? it.accept(answers.remove(0)) : it.accept()
        }
    }

    def cleanup() {
        tab.close()
    }

    def cleanupSpec() {
        DOCS.toFile().deleteDir()
    }

    private void open(String path) {
        tab.navigate("http://localhost:$port$path")
    }

    private void choose(String entry, String action) {
        tab.locator("a.entry-link[data-entry=\"$entry\"]").hover()
        tab.locator("[id=\"actions-$entry\"]").getByText(action).click()
    }

    def "folder page: files are renamed, copied, run and deleted from their menu"() {
        given:
        Files.writeString(DOCS.resolve("o'neil notes.txt"), "x")
        Files.writeString(DOCS.resolve("hello.groovy"), "println 'hi from groovy'")
        open("/renderDirectoryContents?directoryName=.")

        when:
        answers << "renamed's.txt"
        choose("o'neil notes.txt", "Rename")

        then:
        assertThat(tab.locator("a.entry-link[data-entry=\"renamed's.txt\"]")).isVisible()

        when:
        answers << "copy.txt"
        choose("renamed's.txt", "Make a Copy")

        then:
        assertThat(tab.locator("a.entry-link[data-entry='copy.txt']")).isVisible()

        when:
        choose("copy.txt", "Delete")

        then:
        assertThat(tab.locator("a.entry-link[data-entry='copy.txt']")).hasCount(0)

        when:
        choose("hello.groovy", "Execute")
        tab.locator("#groovy-exec-run-btn").click()

        then:
        assertThat(tab.locator("#groovy-exec-stdout")).containsText("hi from groovy")
        !errors
    }

    def "folder page: toolbar buttons make a folder, search and upload"() {
        given:
        def upload = Files.writeString(Files.createTempFile("upload", ".txt"), "up")
        open("/renderDirectoryContents?directoryName=.")

        when:
        answers << "made-here"
        tab.locator("button[title='New Folder']").click()

        then:
        assertThat(tab.locator("a.entry-link[data-entry='made-here']")).isVisible()

        when:
        tab.locator("#file-upload").setInputFiles(upload)

        then:
        assertThat(tab.locator("a.entry-link[data-entry=\"${upload.fileName}\"]")).isVisible()

        when:
        tab.locator("button[title='Search Folder']").click()

        then:
        assertThat(tab.locator("#search-dialog")).isVisible()
        assertThat(tab.locator("#search-dialog-path")).hasText("/")

        when:
        tab.locator("#search-cancel").click()
        answers << "fresh"
        tab.locator("button[title='New Markdown']").click()
        assertThat(tab).hasURL(java.util.regex.Pattern.compile(".*fresh\\.md.*"))

        then:
        Files.exists(DOCS.resolve("fresh.md"))
        !errors

        cleanup:
        Files.deleteIfExists(upload)
    }

    def "config page: a datasource opens, is added and is deleted"() {
        given:
        open("/config")
        def card = tab.locator(".datasource-card").filter(new com.microsoft.playwright.Locator.FilterOptions().setHasText("local-db"))

        when:
        card.locator(".datasource-card-name").click()

        then:
        assertThat(tab.locator("[id='local-db-url']")).isVisible()

        when:
        tab.getByText("Add Datasource").click()
        tab.locator("input[placeholder='e.g. myDatabase']").fill("second")
        tab.locator("[id='second-new-url']").fill("jdbc:h2:mem:second")
        tab.getByText("Save & Reload").click()

        then:
        assertThat(tab.locator("[id='second-url']")).hasValue("jdbc:h2:mem:second")

        when:
        tab.locator(".datasource-card").filter(new com.microsoft.playwright.Locator.FilterOptions().setHasText("second"))
                .locator("button[title='Delete datasource']").click()
        tab.getByText("Save & Reload").click()

        then:
        assertThat(tab.locator("[id='second-url']")).hasCount(0)
        asked.last() == "Delete datasource second?"
        !errors
    }

    def "scheduler page: a schedule is added, edited, run and deleted"() {
        given:
        Files.writeString(DOCS.resolve("job.groovy"), "println 'job ran'")
        open("/scheduler")

        when:
        tab.locator("#open-add-dialog-btn").click()
        tab.locator("#cronExpression").fill("0 0 0 1 1 ? 2099")
        tab.locator("#scriptFile").fill("job.groovy")
        tab.locator("#add-schedule-form button[type='submit']").click()

        then:
        assertThat(tab.locator("#add-schedule-dialog")).isHidden()
        assertThat(tab.locator(".schedule-edit-btn")).hasCount(1)

        when:
        tab.locator(".schedule-edit-btn").click()
        assertThat(tab.locator("#editScriptFile")).hasValue("job.groovy")
        tab.locator("#editCronExpression").fill("0 0 0 2 1 ? 2099")
        tab.locator("#edit-schedule-form button[type='submit']").click()

        then:
        assertThat(tab.locator("#edit-schedule-dialog")).isHidden()
        assertThat(tab.locator("#schedules-list")).containsText("0 0 0 2 1 ? 2099")

        when:
        tab.locator(".schedule-execute-btn").click()

        then:
        assertThat(tab.locator("#logs-content-panel")).containsText("job ran")

        when:
        tab.locator("#logs-clear-btn").click()

        then:
        assertThat(tab.locator("#logs-list-panel")).containsText("No logs found.")
        assertThat(tab.locator(".last-ran-value")).hasText("Never")

        when:
        tab.locator("#logs-dialog-close").click()
        tab.locator("#schedules-list button[hx-delete]").click()

        then:
        assertThat(tab.locator(".schedule-edit-btn")).hasCount(0)
        !errors
    }

    def "wiki page: the cache badge and a swapped-in schema check have working buttons"() {
        given:
        DriverManager.getConnection("jdbc:h2:mem:actions;DB_CLOSE_DELAY=-1", "sa", "").withCloseable {
            it.createStatement().execute("CREATE TABLE IF NOT EXISTS instrument (name VARCHAR(20), extra INT)")
        }
        Files.writeString(DOCS.resolve("blocks.md"), """\
```groovy-exec
println 'cached'
```

```database-metadata
table:
  name: instrument
  schema: PUBLIC
  datasource: local-db
columns:
  name:
    h2-type: varchar(20)
```
""")
        tab.context().grantPermissions(["clipboard-read", "clipboard-write"])
        open("/markdown?filename=blocks.md")

        when:
        assertThat(tab.locator("#markdown-content, body").first()).containsText("instrument")
        tab.reload()
        tab.locator(".cache-files-badge").click()

        then:
        assertThat(tab.locator("#cache-clear-dialog")).isVisible()

        when:
        tab.locator("#clearCacheCancel").click()
        tab.locator(".db-meta-check-btn").click()
        tab.locator(".db-meta-copy-btn").click()

        then:
        assertThat(tab.locator(".db-meta-copy-btn")).containsText("Copied")
        !errors
    }

    def "groovy playground: runs on load and as you type, saves and resets"() {
        given:
        open("/groovy-playground")

        expect:
        assertThat(tab.locator("#renderMode")).hasValue("csv-table-with-header")
        assertThat(tab.locator("#preview th").first()).hasText("N")

        when:
        tab.locator("#renderMode").selectOption("text")
        tab.locator("#editor").fill("'typed result'")

        then:
        assertThat(tab.locator("#preview")).containsText("typed result")
        assertThat(tab.locator("#saveStatus")).hasText("Autosaved")

        when:
        tab.locator("#saveAsBtn").click()
        tab.locator("#saveAsInput").fill("scripts/saved.groovy")
        tab.locator("#saveAsConfirmBtn").click()

        then:
        assertThat(tab.locator("#saveStatus")).hasText("Saved to scripts/saved.groovy")
        Files.readString(DOCS.resolve("scripts/saved.groovy")) == "'typed result'"

        when:
        tab.locator("#resetBtn").click()

        then:
        assertThat(tab.locator("#renderMode")).hasValue("csv-table-with-header")
        assertThat(tab.locator("#preview th").first()).hasText("N")
        !errors
    }

    def "pomodoro page: the timer runs, pauses and takes a chosen time"() {
        given:
        open("/pomodoro")

        when:
        answers << "10"
        tab.locator("#chooseTimeButton").click()

        then:
        assertThat(tab.locator("#pauseResumeText")).hasText("Pause")
        assertThat(tab.locator("#timer")).hasText(java.util.regex.Pattern.compile("09:5\\d"))

        when:
        tab.locator("#pauseResumeButton").click()

        then:
        assertThat(tab.locator("#pauseResumeText")).hasText("Resume")

        when: "the saved state is read back"
        tab.waitForTimeout(500)
        tab.reload()

        then:
        assertThat(tab.locator("#pauseResumeText")).hasText("Resume")
        assertThat(tab.locator("#timer")).hasText(java.util.regex.Pattern.compile("09:5\\d"))
        !errors
    }

    def "flashcard pages: a card is added, revealed and rated with a key"() {
        given:
        open("/flashcards/new")
        tab.locator("[name='topic']").fill("maths")
        tab.locator("[name='question']").fill("two plus two?")
        tab.locator("[name='answer']").fill("four")
        tab.locator("form button[type='submit']").click()

        when:
        open(path)

        then:
        assertThat(tab.getByText("four")).isHidden()

        when:
        tab.getByText("Show Answer").click()
        assertThat(tab.getByText("four")).isVisible()
        tab.keyboard().press("0")
        tab.waitForLoadState()

        then:
        assertThat(tab.getByText("Show Answer").or(tab.getByText(done))).isVisible()
        !errors

        where:
        path                        | done
        "/flashcards/review"        | "All caught up!"
        "/flashcards/review/random?n=1" | "Session complete!"
    }
}
