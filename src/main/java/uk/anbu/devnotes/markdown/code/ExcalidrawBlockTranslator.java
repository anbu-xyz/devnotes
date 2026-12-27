package uk.anbu.devnotes.markdown.code;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import uk.anbu.devnotes.util.DocsPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static j2html.TagCreator.div;

/**
 * Turns an {@code excalidraw} block into an element that the browser draws. The block holds
 * either the scene JSON or the path of a {@code .excalidraw} file inside the docs folder.
 */
public class ExcalidrawBlockTranslator {

    public static final String EXTENSION = ".excalidraw";

    private final Path docsDirectory;

    public ExcalidrawBlockTranslator(Path docsDirectory) {
        this.docsDirectory = docsDirectory;
    }

    public String render(String blockContent) {
        var content = blockContent.strip();
        return content.startsWith("{") ? renderScene(content, null) : renderFile(content);
    }

    public String renderFile(String file) {
        if (!file.endsWith(EXTENSION) || file.contains("\n")) {
            return error("Expected the path of an " + EXTENSION + " file, or the scene JSON");
        }
        try {
            var path = DocsPaths.resolve(docsDirectory, file);
            if (!Files.isRegularFile(path)) {
                return error("Drawing not found: " + file);
            }
            return renderScene(Files.readString(path, StandardCharsets.UTF_8), file);
        } catch (DocsPaths.OutsideDocsException e) {
            return error(e.getMessage() + ": " + file);
        } catch (IOException e) {
            return error("Could not read " + file + ": " + e.getMessage());
        }
    }

    private String renderScene(String json, String file) {
        var name = file == null ? "the drawing" : file;
        try {
            var scene = new ObjectMapper().readTree(json);
            if (scene == null || !scene.path("elements").isArray()) {
                return error("Not an Excalidraw scene: " + name);
            }
        } catch (JsonProcessingException e) {
            return error("Invalid JSON in " + name + ": " + e.getOriginalMessage());
        }
        var block = div().withClass("excalidraw-block").attr("data-scene", json);
        if (file != null) {
            block.attr("data-file", file);
        }
        return block.render();
    }

    private static String error(String message) {
        return div().withClass("excalidraw-error").withText(message).render();
    }
}
