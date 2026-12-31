package uk.anbu.devnotes.markdown

import spock.lang.Specification

import java.time.LocalDate

class TodoCompletionSpec extends Specification {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 31)

    private static String page(String yaml) {
        "# Todo\n\n```todo\n$yaml```\n\nafter\n"
    }

    def "an item completed #days days ago is #outcome"() {
        given:
        def before = page("""\
items:
  - summary: old
    status: completed
    completed: ${TODAY.minusDays(days)}
  - summary: open
    status: in-progress
""")

        expect:
        TodoCompletion.dateAndExpire(before, TODAY).removed() == removed
        TodoCompletion.date(before, TODAY).markdown() == before

        where:
        days | outcome   | removed
        59   | "kept"    | []
        60   | "deleted" | ["old"]
        400  | "deleted" | ["old"]
    }

    def "only the deleted items' lines go, and comments and layout stay"() {
        given:
        def before = page('''\
# my thresholds
thresholds: {age: {green: 1}}
items:
  - summary: first   # keep me
    status: not-started

  - summary: gone
    status: completed
    completed: 2026-01-01
    description: |
      line one

      # not a comment
  # about the next one
  - summary: last
    created: 2026-01-01
  -
    summary: gone too
    status: completed
    completed: 2026-01-02
''')

        when:
        def result = TodoCompletion.dateAndExpire(before, TODAY)

        then:
        result.removed() == ["gone", "gone too"]
        result.markdown() == page('''\
# my thresholds
thresholds: {age: {green: 1}}
items:
  - summary: first   # keep me
    status: not-started

  # about the next one
  - summary: last
    created: 2026-01-01
''')
    }

    def "completed items are dated and the date is taken from others"() {
        given:
        def before = page('''\
items:
- summary: done
  status: completed
  created: 2026-01-01
- status: completed
  summary: status first
- summary: empty date
  completed:
  status: completed
- summary: reopened
  status: in-progress
  completed: 2026-01-01
- completed: 2026-01-01
  summary: date first
''')

        expect:
        TodoCompletion.dateAndExpire(before, TODAY).markdown() == page('''\
items:
- summary: done
  status: completed
  completed: 2026-12-31
  created: 2026-01-01
- status: completed
  completed: 2026-12-31
  summary: status first
- summary: empty date
  completed: 2026-12-31
  status: completed
- summary: reopened
  status: in-progress
- summary: date first
''')
    }

    def "blocks in lists and quotes keep their prefix and CRLF endings, and several are handled"() {
        given:
        def before = "- list\r\n\r\n  ```todo\r\n  items:\r\n    - summary: a\r\n      status: completed\r\n  ```\r\n\r\n" +
                "> ```todo\r\n> items:\r\n> - summary: b\r\n>   status: completed\r\n>   completed: 2020-01-01\r\n> ```\r\n"

        when:
        def result = TodoCompletion.dateAndExpire(before, TODAY)

        then:
        result.removed() == ["b"]
        result.markdown() == "- list\r\n\r\n  ```todo\r\n  items:\r\n    - summary: a\r\n      status: completed\r\n" +
                "      completed: 2026-12-31\r\n  ```\r\n\r\n> ```todo\r\n> items: []\r\n> ```\r\n"
    }

    def "#what is left alone"() {
        when:
        def result = TodoCompletion.dateAndExpire(page, TODAY)

        then:
        result.markdown() == page
        result.problems().size() == problems

        where:
        what                        | problems | page
        "an example in a block"     | 0        | "````markdown\n```todo\nitems:\n- summary: x\n  status: completed\n```\n````\n"
        "an empty block"            | 0        | "```todo\n```\n"
        "a block without items"     | 0        | "```todo\nthresholds: {}\n```\n"
        "a block that is not YAML"  | 1        | "```todo\nitems: [\n```\n"
        "items on one line"         | 1        | "```todo\nitems: [{summary: x, status: completed}]\n```\n"
    }
}
