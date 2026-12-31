package uk.anbu.devnotes.controller

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver
import org.jsoup.Jsoup
import spock.lang.IgnoreIf
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.module.NodeRunner
import uk.anbu.devnotes.service.ConfigService

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Duration

class JavascriptPlaygroundControllerSpec extends Specification {

    static boolean noNode() {
        new NodeRunner().installation().isEmpty()
    }

    @TempDir
    Path docs

    private JavascriptPlaygroundController controller(NodeRunner node = new NodeRunner()) {
        def config = Stub(ConfigService) { getDocsDirectory() >> docs.toString() }
        def templates = TemplateEngine.create(new DirectoryCodeResolver(Paths.get("src/main/jte")), ContentType.Html)
        new JavascriptPlaygroundController(node, templates, config)
    }

    private static NodeRunner missing() {
        new NodeRunner({ Optional.empty() }, Duration.ofSeconds(5), 1000)
    }

    private String run(String script, String mode = "text", NodeRunner node = new NodeRunner()) {
        controller(node).execute([script: script, renderMode: mode]).body
    }

    def "without node the page says so, Run is disabled and running reports it"() {
        when:
        def page = Jsoup.parse(controller(missing()).page().body)

        then:
        page.select(".node-info.missing").text().contains("Node.js was not found")
        page.select("#runBtn").hasAttr("disabled")
        run("console.log(1)", "text", missing()).contains("Node.js was not found")
    }

    def "a node that cannot be started counts as missing"() {
        given:
        def broken = Files.writeString(docs.resolve("node.exe"), "not a program")
        def node = new NodeRunner({ Optional.of(broken) }, Duration.ofSeconds(5), 1000)

        expect:
        node.installation().isEmpty()
        run("1", "text", node).contains("js-errors")
    }

    def "only absolute PATH entries are searched"() {
        given:
        def tool = Files.writeString(docs.resolve("node.exe"), "")
        tool.toFile().setExecutable(true)

        expect:
        NodeRunner.findOnPath(["relative", "", docs.toString()].join(File.pathSeparator), "node.exe").get() == tool
        NodeRunner.findOnPath(".", "node.exe").isEmpty()
        NodeRunner.findOnPath(null, "node.exe").isEmpty()
    }

    def "the draft and mode are restored, and an unknown mode is not"() {
        given:
        controller().autosave([script: "console.log('kept')", renderMode: mode])

        when:
        def page = controller(missing()).page().body

        then:
        page.contains("kept")
        page.contains('data-render-mode="' + shown + '"')

        where:
        mode     | shown
        "html"   | "html"
        "bogus"  | "text"
    }

    def "a script is saved only inside the docs folder"() {
        expect:
        controller().save("scripts/a.js", "1").statusCode.value() == 200
        Files.readString(docs.resolve("scripts/a.js")) == "1"
        controller().save(path, "1").statusCode.value() == 400

        where:
        path << ["../a.js", ""]
    }

    def "a failure to write is reported"() {
        given:
        Files.writeString(docs.resolve("config"), "a file where a folder is needed")

        expect:
        controller().autosave([script: "1"]).statusCode.value() == 500
        controller().save("config/x.js", "1").statusCode.value() == 500
        controller().page().statusCode.value() == 200
    }

    @IgnoreIf({ JavascriptPlaygroundControllerSpec.noNode() })
    def "shows what is printed in the #mode mode"() {
        expect:
        Jsoup.parse(run(script, mode)).select(selector).text() == text

        where:
        mode                    | script                               | selector | text
        "text"                  | "console.log('<é>')"                 | "pre"    | "<é>"
        "html"                  | "console.log('<b>bold</b>')"         | "b"      | "bold"
        "csv-table-with-header" | "console.log('a,b'); console.log('1,2')" | "td" | "1 2"
    }

    @IgnoreIf({ JavascriptPlaygroundControllerSpec.noNode() })
    def "require resolves from the docs folder, and errors come with the exit code"() {
        given:
        Files.writeString(docs.resolve("helper.js"), "module.exports = 'helped'")

        when:
        def html = run("console.log(require('./helper')); console.error('warned'); process.exit(3)")

        then:
        html.contains("helped")
        html.contains("warned")
        html.contains("Exit code 3")
    }

    @IgnoreIf({ JavascriptPlaygroundControllerSpec.noNode() })
    def "a script that runs too long is stopped, with its children"() {
        given:
        def node = new NodeRunner({ NodeRunner.findOnPath(System.getenv("PATH"), nodeName()) },
                Duration.ofSeconds(2), 1000)

        when:
        def html = run('''
const child = require('child_process').spawn(process.execPath, ['-e', 'setInterval(() => {}, 100)'], {stdio: 'inherit'});
console.log('child ' + child.pid);
setInterval(() => {}, 100);
''', "text", node)
        def pid = (html =~ /child (\d+)/)[0][1] as long

        then:
        html.contains("took too long")
        ProcessHandle.of(pid).map { it.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS); it.alive }
                .orElse(false) == false
    }

    @IgnoreIf({ JavascriptPlaygroundControllerSpec.noNode() })
    def "long output is cut off"() {
        given:
        def node = new NodeRunner({ NodeRunner.findOnPath(System.getenv("PATH"), nodeName()) },
                Duration.ofSeconds(20), 100)

        expect:
        run("console.log('x'.repeat(5000))", "text", node).contains("has been cut off")
    }

    private static String nodeName() {
        System.getProperty("os.name").startsWith("Windows") ? "node.exe" : "node"
    }
}
