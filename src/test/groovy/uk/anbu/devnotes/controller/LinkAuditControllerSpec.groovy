package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.springframework.http.HttpStatus
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.service.ConfigService
import uk.anbu.devnotes.service.EditLockService
import uk.anbu.devnotes.service.LinkAuditService
import uk.anbu.devnotes.service.LinkAuditService.Action

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class LinkAuditControllerSpec extends Specification {

    @TempDir
    Path docs

    EditLockService locks = new EditLockService()
    LinkAuditService service = new LinkAuditService(Stub(ConfigService) { getDocsDirectory() >> { docs.toString() } }, locks)

    LinkAuditController controller() {
        def path = Paths.get("src/main/jte")
        new LinkAuditController(service,
                TemplateEngine.create(new DirectoryCodeResolver(path), path, ContentType.Html))
    }

    void page(String name, String content = "") {
        def file = docs.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
    }

    String read(String name) {
        Files.readString(docs.resolve(name))
    }

    def "lists broken links of both kinds with their line, and suggestions"() {
        given:
        page("shopping list.md")
        page("a.md", "# A\n\n[[shoping list]] and [gone](no/such.md)\n[pic](missing.png) [out](../x.md)")

        when:
        def broken = service.audit().broken()

        then:
        broken*.link() == ["[[shoping list]]", "[gone](no/such.md)", "[pic](missing.png)", "[out](../x.md)"]
        broken*.line() == [3, 3, 4, 4]
        broken[0].suggestions() == ["shopping list.md"]
        broken*.canCreate() == [true, true, false, true]
    }

    def "working, external and quoted links are not reported"() {
        given:
        page("b.md")
        page("sub/c.md")
        page("a.md", """---
title: "[[nope]]"
---
[[b]] [[B|bee]] [[sub/c]] [x](b.md) [y](/sub/c.md#part) [z](sub) [w](https://e.com) <mailto:a@b.c> [top](#here)
`[[nope]]` [red][[nope]][/red] [groovy]'[[nope]]'[/groovy] ![i](nope.png) <span>[[..]]</span>

    [[nope]]

```
[[nope]] [n](nope.md)
```
""")

        expect:
        service.audit().broken() == []
    }

    def "links in a sub folder page resolve as the view opens them"() {
        given:
        page("sub/b.md")
        page("sub/a.md", "[[b]] [b](b.md)")

        expect: "a wiki name looks beside the page, an ordinary link from the docs folder"
        service.audit().broken()*.link() == ["[b](b.md)"]
    }

    def "lists ambiguous names and pages nothing links to"() {
        given:
        page("x/dup.md")
        page("yy/dup.md")
        page("index.md", "[[dup]]")
        page("self.md", "[[self]]")

        when:
        def report = service.audit()

        then:
        report.ambiguous()*.matches() == [["x/dup.md", "yy/dup.md"]]
        report.unlinked() == ["self.md", "yy/dup.md"]
    }

    def "a file that is not text is skipped"() {
        given:
        Files.write(docs.resolve("bad.md"), [0xff, 0xfe, 0xff] as byte[])

        expect:
        service.audit().broken() == []
    }

    def "#action on #link gives #expected and leaves the rest of the file alone"() {
        given:
        page("good page.md")
        page("other.md")
        page("a.md", "# T\r\n\r\nsee $link here\r\nand [[keep]]\r\n")
        def finding = service.audit().broken().first()

        when:
        def change = service.apply("a.md", finding.start(), finding.version(), action, target)

        then:
        change.before() == link
        read("a.md") == "# T\r\n\r\nsee $expected here\r\nand [[keep]]\r\n"

        where:
        link                         | action          | target         || expected
        "[[goood page]]"             | Action.RETARGET | "good page.md" || "[[good page]]"
        "[[bad|the text]]"           | Action.RETARGET | "other"        || "[[other|the text]]"
        "[[bad]]"                    | Action.REMOVE   | null           || "bad"
        "[[bad|the text]]"           | Action.REMOVE   | null           || "the text"
        "[some *text*](bad.md)"      | Action.RETARGET | "good page.md" || "[some *text*](<good page.md>)"
        '[t](bad.md "tip")'          | Action.RETARGET | "other.md"     || '[t](other.md "tip")'
        "[some *text*](bad.md)"      | Action.REMOVE   | null           || "some *text*"
    }

    def "choosing a match for an ambiguous name keeps the text shown, also in a table"() {
        given:
        page("x/dup.md")
        page("yy/dup.md")
        page("a.md", "| h |\n|---|\n| [[dup]] |\n")
        def finding = service.audit().ambiguous().first()

        when:
        service.apply("a.md", finding.start(), finding.version(), Action.RETARGET, "yy/dup.md")

        then:
        read("a.md") == "| h |\n|---|\n| [[yy/dup\\|dup]] |\n"
        service.audit().ambiguous() == []
    }

    def "a preview writes nothing"() {
        given:
        page("a.md", "[[bad]]")
        def finding = service.audit().broken().first()

        when:
        def response = controller().preview("a.md", finding.start(), finding.version(), Action.REMOVE, null)

        then:
        response.body.after() == "bad"
        read("a.md") == "[[bad]]"
    }

    def "refuses #reason"() {
        given:
        page("other.md")
        page("sub/other.md")
        page("sub/a.md", "[[bad]]")
        def finding = service.audit().broken().first()
        if (reason == "a page open in the editor") {
            locks.tryAcquireLock("/sub/a.md", "t", false)
        }

        when:
        def response = controller().apply(name, finding.start() + shift, version ?: finding.version(),
                Action.RETARGET, target)

        then:
        response.statusCode == status
        response.body.contains(message)
        read("sub/a.md") == "[[bad]]"

        where:
        reason                        | name       | shift | version | target         || status                 | message
        "a changed file"              | "sub/a.md" | 0     | "old"   | "sub/other.md" || HttpStatus.CONFLICT    | "has changed"
        "a page open in the editor"   | "sub/a.md" | 0     | null    | "sub/other.md" || HttpStatus.CONFLICT    | "open in the editor"
        "an unknown page"             | "../a.md"  | 0     | null    | "sub/other.md" || HttpStatus.BAD_REQUEST | "No page"
        "a position without a link"   | "sub/a.md" | 1     | null    | "sub/other.md" || HttpStatus.BAD_REQUEST | "no link"
        "a missing target"            | "sub/a.md" | 0     | null    | "nothing"      || HttpStatus.BAD_REQUEST | "No page named"
        "no target"                   | "sub/a.md" | 0     | null    | null           || HttpStatus.BAD_REQUEST | "No page named"
        "a target a namesake shadows" | "sub/a.md" | 0     | null    | "other.md"     || HttpStatus.BAD_REQUEST | "beside this one"
    }

    def "the page shows findings and actions"() {
        given:
        page("x/dup.md")
        page("yy/dup.md")
        page("a.md", "[[dup]] [[missing]] <b>")

        when:
        def html = controller().page().body

        then:
        ["[[missing]]", "Use x/dup.md", "Remove link", "Create page", "Unlinked Pages"].every { html.contains(it) }
    }

    def "the page is fine with nothing to report, and says so when it cannot look"() {
        given:
        def failing = Stub(LinkAuditService) { audit() >> { throw new IOException("boom") } }

        expect:
        controller().page().body.contains("No broken links found")
        new LinkAuditController(failing, null).page().statusCode == HttpStatus.INTERNAL_SERVER_ERROR
    }
}
