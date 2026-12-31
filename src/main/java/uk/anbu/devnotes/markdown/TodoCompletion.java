package uk.anbu.devnotes.markdown;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import uk.anbu.devnotes.mdtransform.block.TodoConfig;
import uk.anbu.devnotes.util.FencedBlockRewriter;
import uk.anbu.devnotes.util.FencedBlocks;

import java.io.IOException;
import java.io.StringReader;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Dates the completed items of the {@code ```todo} blocks of a page, and removes those completed long
 * ago. Only the lines of the affected items change.
 */
public final class TodoCompletion {

    /** How long a completed item is kept. */
    public static final int DAYS_KEPT = 60;

    private static final Pattern DASH = Pattern.compile("^\\s*-(\\s.*)?$");

    /**
     * @param markdown the page afterwards
     * @param removed  the summaries of the items removed
     * @param problems why blocks were left as they are
     */
    public record Result(String markdown, List<String> removed, List<String> problems) {
    }

    private TodoCompletion() {
    }

    /** Gives completed items without a date today's, and takes the date from all other items. */
    public static Result date(String markdown, LocalDate today) {
        return apply(markdown, today, false);
    }

    /** As {@link #date}, also removing the items completed {@link #DAYS_KEPT} or more days ago. */
    public static Result dateAndExpire(String markdown, LocalDate today) {
        return apply(markdown, today, true);
    }

    private static Result apply(String markdown, LocalDate today, boolean expire) {
        var removed = new ArrayList<String>();
        var problems = new ArrayList<String>();
        var parser = Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS).build();
        var blocks = FencedBlocks.in(parser.parse(markdown)).stream()
                .filter(TodoCompletion::isTodo)
                .toList();
        var updated = markdown;
        // from the end, so that the lines of the blocks still to do do not move
        for (var block : blocks.reversed()) {
            try {
                var gone = new ArrayList<String>();
                var content = change(block.getLiteral(), today, expire, gone);
                if (content.isPresent()) {
                    updated = FencedBlockRewriter.replaceContent(updated, block, content.get());
                    removed.addAll(0, gone);
                }
            } catch (IOException | RuntimeException e) {
                problems.add("The todo block at line " + (block.getSourceSpans().getFirst().getLineIndex() + 1)
                        + " was left as it is: " + e.getMessage());
            }
        }
        return new Result(updated, removed, problems);
    }

    private static boolean isTodo(FencedCodeBlock block) {
        return block.getInfo() != null && block.getInfo().strip().split("\\s+")[0].equals("todo");
    }

    /** The block's new content, or empty when there is nothing to change. */
    private static Optional<String> change(String yaml, LocalDate today, boolean expire, List<String> removed)
            throws IOException {
        if (yaml.isBlank()) {
            return Optional.empty();
        }
        var items = read(yaml).getItems();
        if (items == null || items.isEmpty()) {
            return Optional.empty();
        }
        var sequence = itemNodes(yaml);
        var lines = new ArrayList<>(Arrays.asList(yaml.split("\n", -1)));
        var changed = false;
        // from the last item, so that the lines of the earlier ones do not move
        for (int i = items.size() - 1; i >= 0; i--) {
            var item = items.get(i);
            var completed = item.getStatus() == TodoConfig.TodoStatus.COMPLETED;
            var expired = expire && completed && item.getCompleted() != null
                    && !item.getCompleted().isAfter(today.minusDays(DAYS_KEPT));
            var undated = completed && item.getCompleted() == null;
            var stale = !completed && item.getCompleted() != null;
            if (!expired && !undated && !stale) {
                continue;
            }
            if (sequence.getFlowStyle() == DumperOptions.FlowStyle.FLOW
                    || !(sequence.getValue().get(i) instanceof MappingNode node)
                    || node.getFlowStyle() == DumperOptions.FlowStyle.FLOW) {
                throw new IOException("its items are not written one field to a line");
            }
            if (expired) {
                remove(lines, node);
                removed.add(0, item.getSummary());
            } else if (undated) {
                addDate(lines, node, today);
            } else {
                removeDate(lines, node);
            }
            changed = true;
        }
        if (!changed) {
            return Optional.empty();
        }
        var result = String.join("\n", lines);
        if (removed.size() == items.size()) {
            // a key without a value would not be read as an empty list
            result = result.replaceFirst("(?m)^items:[ \\t]*(#.*)?$", "items: []");
        }
        var after = read(result).getItems();
        if (after == null || after.size() != items.size() - removed.size()) {
            throw new IOException("changing it would have damaged it");
        }
        return Optional.of(result);
    }

    private static TodoConfig read(String yaml) throws IOException {
        return new ObjectMapper(new YAMLFactory())
                .registerModule(new JavaTimeModule())
                .readValue(yaml, TodoConfig.class);
    }

    private static SequenceNode itemNodes(String yaml) throws IOException {
        if (new Yaml().compose(new StringReader(yaml)) instanceof MappingNode root) {
            var items = tuple(root, "items");
            if (items.isPresent() && items.get().getValueNode() instanceof SequenceNode sequence) {
                return sequence;
            }
        }
        throw new IOException("its items cannot be found");
    }

    private static Optional<NodeTuple> tuple(MappingNode mapping, String key) {
        return mapping.getValue().stream()
                .filter(tuple -> tuple.getKeyNode() instanceof ScalarNode name && name.getValue().equals(key))
                .findFirst();
    }

    private static void remove(List<String> lines, MappingNode item) {
        var first = item.getStartMark().getLine();
        while (!DASH.matcher(lines.get(first)).matches()) {
            first--;
        }
        var end = item.getEndMark().getLine();
        // the item ends where the next thing starts, which is usually the start of a line
        if (end < lines.size() && !lines.get(end)
                .substring(0, Math.min(item.getEndMark().getColumn(), lines.get(end).length())).isBlank()) {
            end++;
        }
        end = Math.min(end, lines.size());
        var indent = indent(lines.get(first));
        // blank lines and comments before the next item stay; a final empty string is the last line end
        while (end - 1 > first && (lines.get(end - 1).isBlank()
                || lines.get(end - 1).strip().startsWith("#") && indent(lines.get(end - 1)) <= indent)) {
            end--;
        }
        lines.subList(first, end).clear();
    }

    private static int indent(String line) {
        return line.length() - line.stripLeading().length();
    }

    private static void addDate(List<String> lines, MappingNode item, LocalDate today) {
        var existing = tuple(item, "completed");
        var key = (existing.isPresent() ? existing : tuple(item, "status")).orElseThrow().getKeyNode();
        var line = key.getStartMark().getLine();
        var column = key.getStartMark().getColumn();
        var before = lines.get(line).substring(0, column);
        if (existing.isPresent()) {
            lines.set(line, before + "completed: " + today);
        } else {
            lines.add(line + 1, " ".repeat(column) + "completed: " + today);
        }
    }

    private static void removeDate(List<String> lines, MappingNode item) {
        var key = tuple(item, "completed").orElseThrow().getKeyNode();
        var line = key.getStartMark().getLine();
        var before = lines.get(line).substring(0, key.getStartMark().getColumn());
        if (before.isBlank()) {
            lines.remove(line);
        } else {
            // the date is on the item's dash line, so the next field moves up to it
            lines.set(line, before + lines.get(line + 1).stripLeading());
            lines.remove(line + 1);
        }
    }
}
