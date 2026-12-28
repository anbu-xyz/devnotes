package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.output.StringOutput
import gg.jte.resolve.DirectoryCodeResolver
import org.jsoup.Jsoup
import spock.lang.Specification
import uk.anbu.devnotes.types.FrontMatter

import java.nio.file.Paths

class MarkdownViewerTemplateSpec extends Specification {

    def "tags and description follow the page's title, or lead when it has none"() {
        given:
        def engine = TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")),
                Paths.get("target/jte-test-classes"), ContentType.Html)
        def output = new StringOutput()

        when:
        engine.render("render/markdown-viewer.jte", [title: "t", htmlContent: html, markdownFile: "a.md",
                lastModifiedTime: "now", mermaidBlockCount: 0, cacheFileCount: 0,
                frontMatter: new FrontMatter(null, ["vets"], "About vets", "wiki", [:])], output)
        def first = Jsoup.parse(output.toString()).select("#markdownViewer > *").take(3)
                .collect { it.className() ?: it.tagName() }

        then:
        first == order

        where:
        html                               || order
        "<h1>Vets</h1>\n<p>text</p>\n"     || ["h1", "fm-metadata", "p"]
        "<p>text</p>\n<h1>Later</h1>\n"    || ["fm-metadata", "p", "h1"]
    }
}
