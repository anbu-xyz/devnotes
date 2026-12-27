package uk.anbu.devnotes.service

import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

class TodoServiceSpec extends Specification {

    static final String PAGE = '''# Todo

intro

```todo
thresholds:
  age:
    green: 3
items:
- summary: first
  created: 2026-01-01
  status: in-progress
- summary: second
  created: 2026-01-02
  due: 2026-02-01
  description: more
```

## Fleeting

- a thought
'''

    @TempDir
    Path tempDir

    EditLockService locks = new EditLockService()
    TodoService service

    def setup() {
        service = new TodoService(Stub(ConfigService) { getDocsDirectory() >> tempDir.toString() }, locks)
    }

    private void write(String text = PAGE) {
        Files.writeString(tempDir.resolve("Todo.md"), text)
    }

    private String read() {
        Files.readString(tempDir.resolve("Todo.md"))
    }

    def "lists items with stable ids and leaves the file alone"() {
        given:
        write()

        when:
        def items = service.list(null)

        then:
        items*.summary == ["first", "second"]
        items*.status == ["in-progress", null]
        items[1].due() == "2026-02-01"
        items*.id == service.list(null)*.id
        read() == PAGE
    }

    def "filtering by #status gives #expected"() {
        given:
        write()

        expect:
        service.list(status)*.summary == expected

        where:
        status        | expected
        "in-progress" | ["first"]
        "not-started" | ["second"]
        "completed"   | []
    }

    def "an item keeps its id when it is renamed"() {
        given:
        write()
        def id = service.list(null)[1].id()

        when:
        def changed = service.update(id, [summary: " renamed ", status: "completed", due: null])

        then:
        changed.id() == id
        service.get(id).summary() == "renamed"
        service.get(id).status() == "completed"
        service.get(id).due() == null
        service.get(id).description() == "more"
        read().contains("id: $id")
        read().startsWith("# Todo\n\nintro\n\n```todo\n")
        read().endsWith("```\n\n## Fleeting\n\n- a thought\n")
        read().contains("green: 3")
    }

    def "status and description can be cleared"() {
        given:
        write()
        def id = service.list(null)[0].id()

        expect:
        service.update(id, [status: null, description: ""]).status() == null
    }

    def "adds at the top, dated today and not started"() {
        given:
        write()

        when:
        def added = service.create([summary: "new", due: "2027-03-04", status: null])

        then:
        added.status() == "not-started"
        added.created() == LocalDate.now().toString()
        service.list(null)*.summary == ["new", "first", "second"]
        service.get(added.id()) == added
    }

    def "creates the #what when it is missing"() {
        given:
        if (text != null) {
            write(text)
        }

        when:
        service.create([summary: "new"])

        then:
        read().startsWith(start)
        service.list(null)*.summary == ["new"]

        where:
        what    | text                                  | start
        "file"  | null                                  | "# Todo\n\n```todo\n"
        "block" | "# Mine\n\ntext\n"                    | "# Mine\n\ntext\n\n```todo\n"
        "items" | "```todo\n```\n\n```sql\nx\n```\n"    | "```todo\nitems:\n"
    }

    def "keeps Windows line endings"() {
        given:
        write(PAGE.replace("\n", "\r\n"))

        when:
        service.create([summary: "new"])

        then:
        !read().replace("\r\n", "").contains("\n")
        service.list(null).size() == 3
    }

    def "deleting one of two identical items does not move its id to the other"() {
        given:
        write("```todo\nitems:\n- summary: twin\n  created: 2026-01-01\n- summary: twin\n  created: 2026-01-01\n```\n")
        def ids = service.list(null)*.id

        when:
        service.delete(ids[0])

        then:
        ids.unique(false).size() == 2
        service.list(null)*.id == [ids[1]]
    }

    def "#problem is refused with #expected and nothing is written"() {
        given:
        write()
        def id = service.list(null)[0].id()

        when:
        action(service, id)

        then:
        def e = thrown(ResponseStatusException)
        e.statusCode == expected
        read() == PAGE

        where:
        problem            | action                                                  | expected
        "an unknown id"    | { s, i -> s.get("nope") }                               | HttpStatus.NOT_FOUND
        "an unknown id"    | { s, i -> s.delete("nope") }                            | HttpStatus.NOT_FOUND
        "no summary"       | { s, i -> s.create([:]) }                               | HttpStatus.BAD_REQUEST
        "a blank summary"  | { s, i -> s.update(i, [summary: " "]) }                 | HttpStatus.BAD_REQUEST
        "an unknown field" | { s, i -> s.update(i, [title: "x"]) }                   | HttpStatus.BAD_REQUEST
        "a number"         | { s, i -> s.create([summary: 1]) }                      | HttpStatus.BAD_REQUEST
        "a bad status"     | { s, i -> s.list("done") }                              | HttpStatus.BAD_REQUEST
        "a bad date"       | { s, i -> s.update(i, [summary: "x", due: "friday"]) }  | HttpStatus.BAD_REQUEST
    }

    def "a block that cannot be read is reported and left alone"() {
        given:
        write("```todo\nitems: [unclosed\n```\n")

        when:
        service.create([summary: "new"])

        then:
        def e = thrown(ResponseStatusException)
        e.statusCode == HttpStatus.UNPROCESSABLE_CONTENT
        read() == "```todo\nitems: [unclosed\n```\n"
    }

    def "changes wait for the editor to be closed, but reading does not"() {
        given:
        write()
        locks.tryAcquireLock("/Todo.md", "token", false)

        when:
        service.create([summary: "new"])

        then:
        def e = thrown(ResponseStatusException)
        e.statusCode == HttpStatus.CONFLICT
        service.list(null).size() == 2
        read() == PAGE
    }
}
