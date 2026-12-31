package uk.anbu.devnotes.service

import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.scheduled.TodoCleanupTask

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

class TodoCleanupServiceSpec extends Specification {

    static final String OLD = "```todo\nitems:\n- summary: old\n  status: completed\n  completed: 2000-01-01\n```\n"

    @TempDir
    Path docs

    List<String> open = []
    ConfigService config = Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }
    EditLockService locks = Stub(EditLockService) { isLocked(_) >> { String page -> page in open } }

    private Path page(String name, String content = OLD) {
        def file = docs.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    def "cleans pages in every folder, but not hidden ones, other files or pages being edited"() {
        given:
        def cleaned = [page("Todo.md"), page("a/b/other.md")]
        def kept = [page(".hidden/x.md"), page("notes.txt"), page("sub/editing.md")]
        def broken = docs.resolve("broken.md")
        Files.write(broken, [0xC3, 0x28] as byte[])
        open << "sub/editing.md"

        when:
        new TodoCleanupTask(new TodoCleanupService(config, locks)).cleanUpTodos()

        then:
        cleaned.every { Files.readString(it) == "```todo\nitems: []\n```\n" }
        kept.every { Files.readString(it) == OLD }
    }

    def "a missing docs folder is nothing to clean"() {
        given:
        docs = docs.resolve("missing")

        when:
        new TodoCleanupService(config, locks).cleanUp(LocalDate.now())

        then:
        noExceptionThrown()
    }
}
