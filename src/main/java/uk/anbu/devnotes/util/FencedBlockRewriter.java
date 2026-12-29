package uk.anbu.devnotes.util;

import org.commonmark.node.FencedCodeBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Changes what is inside one fenced block of a page and leaves every other character as it was. */
public final class FencedBlockRewriter {

    private static final Pattern LINE_END = Pattern.compile("(?<=\n)|(?<=\r)(?!\n)");

    private FencedBlockRewriter() {
    }

    /**
     * The page with the block's content replaced. The fence lines stay, and each new line gets the
     * block's indentation and quote marks and the page's line ending.
     *
     * @param block a block of {@code source}, parsed with block source spans
     */
    public static String replaceContent(String source, FencedCodeBlock block, String content) {
        var lines = new ArrayList<>(List.of(LINE_END.split(source)));
        var spans = block.getSourceSpans();
        var first = spans.getFirst().getLineIndex();
        var last = spans.getLast().getLineIndex();

        var opening = lines.get(first);
        var marker = opening.indexOf(block.getFenceCharacter(), spans.getFirst().getColumnIndex());
        // a list marker is only on the first line; a quote mark is on every line
        var prefix = opening.substring(0, marker).replaceAll("[^>\\s]", " ");

        var ending = opening.substring(opening.stripTrailing().length());
        if (ending.isEmpty()) {
            // the opening fence is the last line of the page
            ending = "\n";
            lines.set(first, opening + ending);
        }
        var lineEnding = ending.substring(ending.indexOf(ending.contains("\r") ? '\r' : '\n'));

        var replacement = content.lines()
                .map(line -> (line.isEmpty() ? prefix.stripTrailing() : prefix + line) + lineEnding)
                .toList();
        var closed = block.getClosingFenceLength() != null;
        var old = lines.subList(first + 1, closed ? last : last + 1);
        old.clear();
        old.addAll(replacement);
        return String.join("", lines);
    }
}
