package uk.anbu.devnotes.mdtransform.block;

import uk.anbu.devnotes.mdtransform.Markdowns;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.Node;
import uk.anbu.devnotes.mdtransform.BlockHandler;
import java.util.Optional;
import java.util.function.Function;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static j2html.TagCreator.div;

/**
 * Turns an {@code excalidraw} block into an element that the browser draws. The block holds
 * either the scene JSON or the path of a {@code .excalidraw} file inside the docs folder.
 */
public class ExcalidrawBlockTranslator implements BlockHandler {

    public static final String EXTENSION = ".excalidraw";

    private final Function<String, Path> docsFile;

    /** @param docsFile the file of that name in the docs folder; rejects a name leading outside it */
    public ExcalidrawBlockTranslator(Function<String, Path> docsFile) {
        this.docsFile = docsFile;
    }

    @Override
    public String type() {
        return "excalidraw";
    }

    /** The drawing's text labels, which is what there is to read in it. */
    @Override
    public Optional<String> markdown(FencedCodeBlock block) {
        var content = block.getLiteral().strip();
        var name = content.startsWith("{") ? "Excalidraw drawing" : "Excalidraw drawing " + content;
        try {
            var json = content;
            if (!content.startsWith("{")) {
                if (!content.endsWith(EXTENSION) || content.contains("\n")) {
                    return Optional.empty();
                }
                json = Files.readString(docsFile.apply(content), StandardCharsets.UTF_8);
            }
            var labels = new StringBuilder();
            for (var element : new ObjectMapper().readTree(json).path("elements")) {
                if ("text".equals(element.path("type").asText()) && !element.path("isDeleted").asBoolean()) {
                    labels.append("\n- ").append(Markdowns.line(element.path("text").asText()));
                }
            }
            return Optional.of("_" + name + (labels.isEmpty() ? ", with no text labels._" : ". Text labels:_" + labels));
        } catch (IOException | IllegalArgumentException e) {
            return Optional.of("_" + name + " could not be read._");
        }
    }

    @Override
    public Optional<Node> html(FencedCodeBlock block) {
        var node = new HtmlBlock();
        node.setLiteral(render(block.getLiteral()));
        return Optional.of(node);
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
            var path = docsFile.apply(file);
            if (!Files.isRegularFile(path)) {
                return error("Drawing not found: " + file);
            }
            return renderScene(Files.readString(path, StandardCharsets.UTF_8), file);
        } catch (IllegalArgumentException e) {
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
