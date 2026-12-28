package uk.anbu.devnotes.markdown

import spock.lang.Specification

class HtmlToMarkdownSpec extends Specification {

    def "#html becomes #markdown"() {
        expect:
        HtmlToMarkdown.convert(html) == markdown

        where:
        html                                             || markdown
        "<h1>A</h1><p>b <em>c</em> <i> </i>d</p>"        || "# A\n\nb _c_  d"
        "one<br>two<!-- note -->"                        || "one\ntwo"
        "<p>x</p>\n<script>bad()</script><button>Go</button>" || "x"
        "<strong>s</strong> <code>a*b</code>"            || "**s** `a*b`"
        "<pre>a\n  b</pre>"                              || "```\na\n  b\n```"
        '<a href="u">link</a> <a>bare</a>'               || "[link](u) bare"
        '<img src="i.png" alt="pic">'                    || "![pic](i.png)"
        "<ul><li>a<ul><li>b</li></ul></li><li>c</li></ul>" || "- a\n  - b\n- c"
        "<ol><li>a</li><li>b</li></ol>"                  || "1. a\n2. b"
        "<blockquote><p>q</p><p>r</p></blockquote>"      || "> q\n> \n> r"
        "<table></table><div></div><span>kept</span>"    || "kept"
        "<table><tr><th>a</th><th>b</th></tr><tr><td>1</td></tr></table>" || "| a | b |\n| --- | --- |\n| 1 |  |"
    }
}
