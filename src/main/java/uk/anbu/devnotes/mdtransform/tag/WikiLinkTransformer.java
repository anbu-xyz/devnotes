package uk.anbu.devnotes.mdtransform.tag;

import java.util.regex.Matcher;
import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.Text;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Turns {@code [[page]]} and {@code [[page|shown text]]} in text into links. Code is left alone, as it
 * is not held in {@link Text} nodes, and so is anything already inside a link or an image.
 */
public final class WikiLinkTransformer {

    /** Start of the tooltip on a link to a page that does not exist yet. */
    public static final String MISSING_TITLE = "Page not found: ";

    private static final Pattern WIKI_LINK = Pattern.compile("\\[\\[([^\\[\\]]+)]]");

    private WikiLinkTransformer() {
    }

    public static void transform(Node node, WikiPageIndex index) {
        var current = node.getFirstChild();
        while (current != null) {
            var next = current.getNext();
            if (current instanceof Text text) {
                replaceLinks(text, index);
            } else if (!(current instanceof Link) && !(current instanceof Image)) {
                transform(current, index);
            }
            current = next;
        }
    }

    /** The text with each {@code [[page]]} written as an ordinary link to the page's path. */
    public static String asMarkdown(String text, WikiPageIndex index) {
        return WIKI_LINK.matcher(text).replaceAll(match -> {
            // a table cell writes the separator as \|
            var parts = match.group(1).split("\\\\?\\|", 2);
            var target = index.resolve(parts[0]);
            if (target.isEmpty()) {
                return Matcher.quoteReplacement(match.group());
            }
            var label = parts.length > 1 && !parts[1].isBlank() ? parts[1].strip() : parts[0].strip();
            var page = target.get().page();
            var destination = page.contains(" ") || page.contains("(") ? "<" + page + ">" : page;
            var missing = target.get().exists() ? "" : " (missing page)";
            return Matcher.quoteReplacement("[" + label + "](" + destination + ")" + missing);
        });
    }

    public static boolean isMissingLink(Node node) {
        return node instanceof Link link && link.getTitle() != null && link.getTitle().startsWith(MISSING_TITLE);
    }

    private static void replaceLinks(Text node, WikiPageIndex index) {
        var literal = node.getLiteral();
        if (!literal.contains("[[")) {
            return;
        }
        var matcher = WIKI_LINK.matcher(literal);
        var copied = 0;
        while (matcher.find()) {
            var parts = matcher.group(1).split("\\|", 2);
            var target = index.resolve(parts[0]);
            if (target.isEmpty()) {
                continue;
            }
            var label = parts.length > 1 && !parts[1].isBlank() ? parts[1].strip() : parts[0].strip();
            var link = new Link("?filename=" + URLEncoder.encode(target.get().page(), StandardCharsets.UTF_8),
                    title(target.get()));
            link.appendChild(new Text(label));

            node.insertBefore(new Text(literal.substring(copied, matcher.start())));
            node.insertBefore(link);
            copied = matcher.end();
        }
        if (copied > 0) {
            node.setLiteral(literal.substring(copied));
        }
    }

    private static String title(WikiPageIndex.Target target) {
        if (!target.exists()) {
            return MISSING_TITLE + target.page();
        }
        return target.otherMatches().isEmpty()
                ? null
                : target.page() + " (also: " + String.join(", ", target.otherMatches()) + ")";
    }
}
