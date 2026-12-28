package uk.anbu.devnotes.markdown.link

import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.markdown.TodoModifier
import uk.anbu.devnotes.markdown.code.DatabaseMetadataBlockTranslator
import uk.anbu.devnotes.module.MarkdownRenderer
import uk.anbu.devnotes.types.Markdown
import uk.anbu.devnotes.types.MarkdownFile

import java.nio.file.Files
import java.nio.file.Path

class WikiLinkSpec extends Specification {

    @TempDir
    Path docs

    def renderer = new MarkdownRenderer(null, null, null, new DatabaseMetadataBlockTranslator(), null)

    def setup() {
        page('Home.md')
        page('Release Notes.md')
        page('notes/Home.md')
        page('notes/Today.md')
        page('a/Deep.md')
        page('b/c/Deep.md')
        page('.git/Hidden.md')
    }

    private void page(String name) {
        def file = docs.resolve(name)
        Files.createDirectories(file.parent)
        Files.writeString(file, '# ' + name)
    }

    private String render(String markdown, String currentFile = 'index.md') {
        renderer.convertMarkdown(new Markdown(markdown), new MarkdownFile(docs, currentFile), [:]).html().trim()
    }

    def "#markdown links to #href"() {
        expect:
        render(markdown, current).contains("<a href=\"?filename=${href}\">${label}</a>")

        where:
        markdown              | current         || href                | label
        '[[Home]]'            | 'index.md'      || 'Home.md'           | 'Home'
        '[[home.md]]'         | 'index.md'      || 'Home.md'           | 'home.md'
        '[[Home]]'            | 'notes/Today.md'|| 'notes%2FHome.md'   | 'Home'
        '[[notes/home]]'      | 'index.md'      || 'notes%2FHome.md'   | 'notes/home'
        '[[Release Notes]]'   | 'index.md'      || 'Release+Notes.md'  | 'Release Notes'
        '[[Today|what now]]'  | 'index.md'      || 'notes%2FToday.md'  | 'what now'
        'see [[ Home ]] now'  | 'index.md'      || 'Home.md'           | 'Home'
    }

    def "the shortest of several pages with one name is used and the others are listed"() {
        expect:
        render('[[deep]]') == '<p><a href="?filename=a%2FDeep.md" title="a/Deep.md (also: b/c/Deep.md)">deep</a></p>'
    }

    def "a missing page is marked and would be created at #created"() {
        expect:
        render(markdown, 'notes/Today.md') ==
                "<p><a href=\"?filename=${created.replace('/', '%2F')}\" title=\"Page not found: ${created}\" class=\"missing-page\">${label}</a></p>"

        where:
        markdown      || created           | label
        '[[Plan]]'    || 'notes/Plan.md'   | 'Plan'
        '[[x/Plan]]'  || 'x/Plan.md'       | 'x/Plan'
        '[[Hidden]]'  || 'notes/Hidden.md' | 'Hidden'
    }

    def "several links and the text around them are kept"() {
        expect:
        render('a [[Home]] b [[Today]] c') ==
                '<p>a <a href="?filename=Home.md">Home</a> b <a href="?filename=notes%2FToday.md">Today</a> c</p>'
    }

    def "links work in headings, lists, emphasis and tables"() {
        when:
        def html = render('''# [[Home]]

- **[[Home]]**

| page |
|------|
| [[Today\\|now]] |
''')

        then:
        html.count('href="?filename=Home.md"') == 2
        html.contains('<td><a href="?filename=notes%2FToday.md">now</a></td>')
    }

    def "#markdown is left as it is"() {
        expect:
        !render(markdown).contains('?filename=Home')

        where:
        markdown << ['`[[Home]]`', '```\n[[Home]]\n```', '    [[Home]]', '[[../Home]]', '[[ ]]', '[[C:/Home]]', '[Home]']
    }

    def "a wiki link inside an ordinary link does not nest a second link"() {
        expect:
        render('[see [[Home]]](other.md)').count('<a ') == 1
    }

    def "other inline tags still work on a line with a link"() {
        expect:
        render('[red]hot[/red] [-v-] [[Home]]').contains('<span class="color-red">hot</span> ✓ <a href="?filename=Home.md">')
    }

    def "quick-adding a todo item leaves existing links working"() {
        given:
        def todo = docs.resolve('Todo.md')
        Files.writeString(todo, '# Todo\n\nsee [[Home]]\n\n## Fleeting\n\n- one\n')

        when:
        TodoModifier.addFleetingItem(todo, 'call [[Today]]')

        then:
        Files.readString(todo).contains('see [[Home]]')
        Files.readString(todo).contains('call [[Today]]')
    }
}
