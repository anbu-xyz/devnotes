package uk.anbu.devnotes.markdown.code.datablock;

import uk.anbu.devnotes.mdtransform.block.ParameterRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Node;
import uk.anbu.devnotes.mdtransform.block.ParameterBlockTranslator;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The data blocks of a parsed page, in document order, each with the shared parameters in effect
 * where it appears. Refresh, edit, export and the data page API all find blocks this way.
 */
public final class DataBlocks {

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    private DataBlocks() {
    }

    /**
     * @param name         the block's {@code name}, or {@code block-N} when it has none or repeats one
     * @param config       null when the YAML cannot be read, in which case {@code error} says why
     * @param sharedParams the overrides, then the values of the {@code parameter} blocks above
     */
    public record DataBlock(String name, FencedCodeBlock fence, YamlCodeblockConfig config,
                            Map<String, Object> sharedParams, String error) {
    }

    /** @param overrides values that take precedence over {@code parameter} blocks, such as URL parameters */
    public static List<DataBlock> read(Node document, Map<String, ?> overrides) {
        var registry = new ParameterRegistry();
        overrides.forEach((name, value) -> {
            if (value != null) {
                registry.put(name, value);
            }
        });
        var blocks = new ArrayList<DataBlock>();
        collect(document, registry, blocks, new HashSet<>());
        return blocks;
    }

    private static void collect(Node parent, ParameterRegistry registry, List<DataBlock> blocks,
                                HashSet<String> names) {
        for (var node = parent.getFirstChild(); node != null; node = node.getNext()) {
            if (node instanceof FencedCodeBlock fence) {
                var info = fence.getInfo() == null ? "" : fence.getInfo().trim();
                if ("parameter".equals(info)) {
                    new ParameterBlockTranslator(registry).renderParameterBlock(fence.getLiteral());
                } else if ("data".equals(info)) {
                    blocks.add(block(fence, registry, blocks.size() + 1, names));
                }
            }
            collect(node, registry, blocks, names);
        }
    }

    private static DataBlock block(FencedCodeBlock fence, ParameterRegistry registry, int position,
                                   HashSet<String> names) {
        YamlCodeblockConfig config = null;
        String error = null;
        try {
            config = YAML.readValue(fence.getLiteral(), YamlCodeblockConfig.class);
        } catch (Exception e) {
            error = e.getMessage();
        }
        var name = config == null || config.getName() == null ? "" : config.getName().strip();
        if (name.isEmpty() || !names.add(name)) {
            name = "block-" + position;
            names.add(name);
        }
        return new DataBlock(name, fence, config, new LinkedHashMap<>(registry.getAll()), error);
    }
}
