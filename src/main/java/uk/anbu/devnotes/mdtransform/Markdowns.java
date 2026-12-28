package uk.anbu.devnotes.mdtransform;

import java.util.List;
import java.util.regex.Pattern;

/** Small pieces of Markdown that handlers are made of. */
public final class Markdowns {

    private static final Pattern BACKTICKS = Pattern.compile("`{3,}");

    private Markdowns() {
    }

    public static String table(List<String> headers, List<? extends List<String>> rows) {
        var table = new StringBuilder(row(headers)).append('\n').append("|").append(" --- |".repeat(headers.size()));
        rows.forEach(values -> table.append('\n').append(row(values)));
        return table.toString();
    }

    private static String row(List<String> values) {
        var row = new StringBuilder("|");
        values.forEach(value -> row.append(' ').append(line(value).replace("|", "\\|")).append(" |"));
        return row.toString();
    }

    /** The text on one line. */
    public static String line(String value) {
        return value == null ? "" : value.strip().replaceAll("\\s*\\R\\s*", " ");
    }

    /** A code block whose fence is longer than any inside the text. */
    public static String fence(String info, String text) {
        var fence = "```";
        var inside = BACKTICKS.matcher(text);
        while (inside.find()) {
            if (inside.group().length() >= fence.length()) {
                fence = inside.group() + "`";
            }
        }
        return fence + info + "\n" + text.stripTrailing() + "\n" + fence;
    }
}
