package uk.anbu.devnotes.controller;

import gg.jte.TemplateEngine;
import gg.jte.TemplateOutput;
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
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.util.DocsPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;

import static uk.anbu.devnotes.mdtransform.block.ExcalidrawBlockTranslator.EXTENSION;

@Slf4j
@RequiredArgsConstructor
@RestController
public class ExcalidrawPlaygroundController {

    private static final String AUTOSAVE_RELATIVE_PATH = "config/excalidraw/last-edited.excalidraw";

    private final TemplateEngine templateEngine;
    private final ConfigService configService;

    /** Opens {@code file} when given, otherwise the autosaved drawing. */
    @GetMapping("/excalidraw-playground")
    public ResponseEntity<String> playground(@RequestParam(required = false) String file) {
        var content = "";
        var savePath = "";
        var loadError = "";
        var source = file == null ? autosavePath() : drawingPath(file);
        try {
            if (source != null && Files.isRegularFile(source)) {
                content = Files.readString(source, StandardCharsets.UTF_8);
                savePath = file == null ? "" : file;
            } else if (file != null) {
                loadError = "Drawing not found: " + file;
            }
        } catch (IOException e) {
            log.error("Error reading drawing {}", source, e);
            loadError = "Could not read the drawing: " + e.getMessage();
        }

        var model = new HashMap<String, Object>();
        model.put("initialContent", content);
        model.put("savePath", savePath);
        model.put("loadError", loadError);
        TemplateOutput output = new StringOutput();
        templateEngine.render("render/excalidraw-playground.jte", model, output);
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(output.toString());
    }

    @PostMapping(value = "/excalidraw-playground/autosave", consumes = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<Void> autosave(@RequestBody String content) {
        return write(autosavePath(), content);
    }

    @PostMapping(value = "/excalidraw-playground/save", consumes = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<Void> save(@RequestParam String savePath, @RequestBody String content) {
        var target = drawingPath(savePath);
        return target == null ? ResponseEntity.badRequest().build() : write(target, content);
    }

    /** The file inside the docs folder, or null if the name is not that of a drawing. */
    private Path drawingPath(String file) {
        if (!file.endsWith(EXTENSION)) {
            return null;
        }
        return DocsPaths.resolveEntry(Path.of(configService.getDocsDirectory()), file);
    }

    private ResponseEntity<Void> write(Path path, String content) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, content, StandardCharsets.UTF_8);
            return ResponseEntity.ok().build();
        } catch (IOException e) {
            log.error("Error saving drawing to {}", path, e);
            return ResponseEntity.internalServerError().build();
        }
    }

    private Path autosavePath() {
        return Path.of(configService.getDocsDirectory()).resolve(AUTOSAVE_RELATIVE_PATH);
    }
}
