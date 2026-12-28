package uk.anbu.devnotes.markdown.code.datablock;

import java.util.regex.Pattern;

/**
 * The check on a query an agent wants to put in a page: one {@code SELECT}, possibly starting with
 * {@code WITH}. It keeps out statements that would commit on their own. It does not prove a query is
 * harmless, as a select can call functions, so the database user's rights are the real limit.
 */
public final class SelectQuery {

    /** Comments, string literals and quoted names, where a ';' or a keyword means nothing. */
    private static final Pattern IGNORED = Pattern.compile(
            "--[^\n]*|/\\*.*?\\*/|'(?:[^']|'')*'|\"(?:[^\"]|\"\")*\"|`[^`]*`", Pattern.DOTALL);
    private static final Pattern STARTS = Pattern.compile("[\\s(]*(select|with)\\b.*",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private SelectQuery() {
    }

    /**
     * The query without surrounding blank space or a closing ';'.
     *
     * @throws IllegalArgumentException when it is not a single select
     */
    public static String check(String query) {
        var trimmed = query == null ? "" : query.strip();
        while (trimmed.endsWith(";")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).strip();
        }
        // in one pass, so that a quote inside a comment, or '--' inside a string, is not misread
        var code = IGNORED.matcher(trimmed).replaceAll(" x ").replaceAll("^(\\s|x\\b)+", "");
        if (!STARTS.matcher(code).matches()) {
            throw new IllegalArgumentException("Only SELECT queries, which may start with WITH, can be added");
        }
        if (code.indexOf(';') >= 0) {
            throw new IllegalArgumentException("Only one statement can be added");
        }
        if (code.indexOf('\'') >= 0 || code.indexOf('"') >= 0 || code.contains("/*")) {
            throw new IllegalArgumentException("The query has an unclosed quote or comment");
        }
        return trimmed;
    }
}
