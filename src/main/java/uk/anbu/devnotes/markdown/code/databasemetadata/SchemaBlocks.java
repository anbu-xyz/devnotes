package uk.anbu.devnotes.markdown.code.databasemetadata;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The {@code database-metadata} blocks of a markdown page: reading and writing them. */
public final class SchemaBlocks {

    private static final String INFO = "database-metadata";
    private static final Pattern BACKTICKS = Pattern.compile("(?m)^\\s*(`{3,})");

    private SchemaBlocks() {
    }

    /** @param firstLine and lastLine, counted from 0, include the fences; indent precedes each line */
    public record Located(DatabaseMetadataConfig config, int firstLine, int lastLine, String indent) {
    }

    /** @throws IllegalArgumentException when a block cannot be read, so that it is never overwritten */
    public static List<Located> find(String markdown) {
        var lines = lines(markdown);
        var parser = Parser.builder()
                .extensions(List.of(YamlFrontMatterExtension.create()))
                .includeSourceSpans(IncludeSourceSpans.BLOCKS)
                .build();
        var found = new ArrayList<Located>();
        parser.parse(markdown).accept(new AbstractVisitor() {
            @Override
            public void visit(FencedCodeBlock block) {
                if (block.getInfo() == null || !INFO.equals(block.getInfo().strip())) {
                    return;
                }
                var spans = block.getSourceSpans();
                var first = spans.getFirst().getLineIndex();
                var last = spans.getLast().getLineIndex();
                var indent = lines.get(first).substring(0, spans.getFirst().getColumnIndex());
                try {
                    var config = mapper().readValue(block.getLiteral(), DatabaseMetadataConfig.class);
                    if (config.getTable() == null || config.getTable().getName() == null) {
                        throw new IllegalArgumentException("The block at line " + (first + 1) + " has no table.name");
                    }
                    found.add(new Located(config, first, last, indent));
                } catch (JsonProcessingException e) {
                    throw new IllegalArgumentException("Cannot read the block at line " + (first + 1) + ": "
                            + e.getOriginalMessage());
                }
            }
        });
        return found;
    }

    public static List<String> lines(String markdown) {
        return new ArrayList<>(List.of(markdown.split("\r?\n", -1)));
    }

    /** The block with its fences, without a trailing line break. */
    public static List<String> write(DatabaseMetadataConfig config) {
        String yaml;
        try {
            yaml = mapper().writeValueAsString(config).stripTrailing();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        // longer than any run of backticks in a description, which would otherwise end the block
        var fence = "```";
        var matcher = BACKTICKS.matcher(yaml);
        while (matcher.find()) {
            if (matcher.group(1).length() >= fence.length()) {
                fence = matcher.group(1) + "`";
            }
        }
        var result = new ArrayList<String>();
        result.add(fence + INFO);
        result.addAll(lines(yaml));
        result.add(fence);
        return result;
    }

    private static ObjectMapper mapper() {
        var mapper = new ObjectMapper(new YAMLFactory()
                .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
                .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
                .enable(YAMLGenerator.Feature.ALWAYS_QUOTE_NUMBERS_AS_STRINGS));
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        return mapper;
    }
}
