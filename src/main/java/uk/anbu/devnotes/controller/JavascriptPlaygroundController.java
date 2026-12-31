package uk.anbu.devnotes.controller;

import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;
import uk.anbu.devnotes.module.GroovyRenderer;
import uk.anbu.devnotes.module.NodeRunner;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.util.DocsPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Set;

@Slf4j
@RequiredArgsConstructor
@RestController
public class JavascriptPlaygroundController {

    private static final String AUTOSAVE_SCRIPT_PATH = "config/javascript-playground/last-edited.js";
    private static final String AUTOSAVE_MODE_PATH = "config/javascript-playground/last-render-mode.txt";
    private static final Set<String> MODES = Set.of("text", "html", "csv-table", "csv-table-with-header");
    private static final String DEFAULT_MODE = "text";
    private static final String DEFAULT_SCRIPT = """
            for (let i = 0; i < 10; i++) {
                console.log(i, i * i);
            }
            """;

    private final NodeRunner node;
    private final TemplateEngine templateEngine;
    private final ConfigService configService;

    @GetMapping("/javascript-playground")
    public ResponseEntity<String> page() {
        try {
            var script = read(AUTOSAVE_SCRIPT_PATH, DEFAULT_SCRIPT);
            var mode = read(AUTOSAVE_MODE_PATH, DEFAULT_MODE).strip();
            var installation = node.installation();
            var output = new StringOutput();
            templateEngine.render("render/javascript-playground.jte", Map.of(
                    "initialContent", script,
                    "initialRenderMode", MODES.contains(mode) ? mode : DEFAULT_MODE,
                    "nodeAvailable", installation.isPresent(),
                    "nodeDescription", installation
                            .map(found -> "Node.js " + found.version() + " (" + found.executable() + ")")
                            .orElse("Node.js was not found on the PATH of the app. Install it, then restart the app.")),
                    output);
            return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(output.toString());
        } catch (Exception e) {
            log.error("Error rendering javascript playground", e);
            return ResponseEntity.internalServerError()
                    .body("Error rendering javascript playground: " + e.getMessage());
        }
    }

    @PostMapping(value = "/javascript-playground/autosave", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> autosave(@RequestBody Map<String, String> body) {
        try {
            write(autosavePath(AUTOSAVE_SCRIPT_PATH), body.getOrDefault("script", ""));
            write(autosavePath(AUTOSAVE_MODE_PATH), body.getOrDefault("renderMode", DEFAULT_MODE));
            return ResponseEntity.ok().build();
        } catch (IOException e) {
            log.error("Error autosaving javascript playground content", e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping(value = "/javascript-playground/save", consumes = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<Void> save(@RequestParam String savePath, @RequestBody String content) {
        try {
            write(DocsPaths.resolveEntry(Paths.get(configService.getDocsDirectory()), savePath), content);
            return ResponseEntity.ok().build();
        } catch (DocsPaths.OutsideDocsException e) {
            return ResponseEntity.badRequest().build();
        } catch (IOException e) {
            log.error("Error saving javascript content to {}", savePath, e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping(value = "/javascript-playground/execute",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> execute(@RequestBody Map<String, String> body) {
        var mode = body.getOrDefault("renderMode", DEFAULT_MODE);
        try {
            var result = node.run(body.getOrDefault("script", ""), Paths.get(configService.getDocsDirectory()));
            return html(toHtml(result, mode));
        } catch (IOException e) {
            log.warn("Could not run a script with Node.js", e);
            return html(errorBlock(e.getMessage()));
        }
    }

    private static String toHtml(NodeRunner.Result result, String mode) {
        var html = new StringBuilder();
        if (!result.output().isEmpty()) {
            html.append(GroovyRenderer.outputToHtml(mode, result.output()));
        }
        if (!result.errors().isEmpty()) {
            html.append(errorBlock(result.errors()));
        }
        if (result.timedOut()) {
            html.append(errorBlock("Stopped: the script took too long."));
        } else if (result.exitCode() != 0) {
            html.append(errorBlock("Exit code " + result.exitCode()));
        }
        if (result.truncated()) {
            html.append(errorBlock("The output was too long and has been cut off."));
        }
        return html.toString();
    }

    private static String errorBlock(String message) {
        return "<pre class=\"js-errors\">" + HtmlUtils.htmlEscape(message, "UTF-8") + "</pre>";
    }

    private static ResponseEntity<String> html(String body) {
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(body);
    }

    private String read(String relativePath, String fallback) throws IOException {
        var path = autosavePath(relativePath);
        return Files.exists(path) ? Files.readString(path, StandardCharsets.UTF_8) : fallback;
    }

    private static void write(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private Path autosavePath(String relativePath) {
        return Paths.get(configService.getDocsDirectory()).resolve(relativePath);
    }
}
