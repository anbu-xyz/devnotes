package uk.anbu.devnotes.markdown;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import org.commonmark.node.FencedCodeBlock;
import uk.anbu.devnotes.mdtransform.MarkdownHandler;
import uk.anbu.devnotes.mdtransform.MarkdownTransform;
import uk.anbu.devnotes.mdtransform.Markdowns;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Page source as it may be shown to an agent: without the headers of its REST blocks. */
public final class RestHeaders {

    private static final YAMLMapper YAML = YAMLMapper.builder()
            .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
            .build();

    private static final MarkdownHandler REST = new MarkdownHandler() {
        @Override
        public String type() {
            return "rest";
        }

        @Override
        public Optional<String> markdown(FencedCodeBlock block) {
            return without(block.getLiteral()).map(yaml -> Markdowns.fence("rest", yaml));
        }
    };

    private RestHeaders() {
    }

    /** The source unchanged, unless a REST block in it has headers or cannot be read. */
    public static String strip(String markdown) {
        var stripped = MarkdownTransform.blocksOnly(List.of(REST)).apply(markdown);
        return stripped.equals(markdown.replace("\r\n", "\n")) ? markdown : stripped;
    }

    /** The block's YAML without headers, or empty when it has none. */
    private static Optional<String> without(String source) {
        try {
            if (!(YAML.readTree(source) instanceof ObjectNode block)) {
                return Optional.empty();
            }
            var names = new ArrayList<String>();
            block.fieldNames().forEachRemaining(name -> {
                if (name.equalsIgnoreCase("headers")) {
                    names.add(name);
                }
            });
            if (names.isEmpty()) {
                return Optional.empty();
            }
            block.remove(names);
            return Optional.of(YAML.writeValueAsString(block));
        } catch (JsonProcessingException e) {
            // where its headers are cannot be told, so none of it is shown
            return Optional.of("# not shown: the block cannot be read");
        }
    }
}
