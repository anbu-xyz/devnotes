package uk.anbu.devnotes.markdown;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import uk.anbu.devnotes.mdtransform.Markdowns;

import java.util.ArrayList;
import java.util.Set;

/** Keeps the tables, lists, headings, links and text of generated HTML, and drops the rest. */
public final class HtmlToMarkdown {

    private static final Set<String> BLOCKS = Set.of("div", "p", "section", "article", "header", "footer",
            "form", "figure", "dl", "dt", "dd", "caption");

    private HtmlToMarkdown() {
    }

    public static String convert(String html) {
        return children(Jsoup.parseBodyFragment(html).body()).replaceAll("\n[ \t]*\n(\\s*\n)+", "\n\n").strip();
    }

    private static String children(Element element) {
        var result = new StringBuilder();
        element.childNodes().forEach(child -> result.append(node(child)));
        return result.toString();
    }

    private static String node(Node node) {
        if (node instanceof TextNode text) {
            return text.text().isBlank() ? (text.getWholeText().contains("\n") ? "" : text.text()) : text.text();
        }
        if (!(node instanceof Element element)) {
            return "";
        }
        var name = element.normalName();
        return switch (name) {
            case "script", "style", "button", "input", "select" -> "";
            case "br" -> "\n";
            case "h1", "h2", "h3", "h4", "h5", "h6" ->
                    block("#".repeat(name.charAt(1) - '0') + " " + children(element).strip());
            case "strong", "b" -> wrap("**", children(element));
            case "em", "i" -> wrap("_", children(element));
            case "code" -> wrap("`", element.wholeText());
            case "pre" -> block(Markdowns.fence("", element.wholeText()));
            case "a" -> element.attr("href").isBlank() ? children(element)
                    : "[" + children(element).strip() + "](" + element.attr("href") + ")";
            case "img" -> "![" + element.attr("alt") + "](" + element.attr("src") + ")";
            case "ul", "ol" -> block(list(element));
            case "table" -> block(table(element));
            case "blockquote" -> block(children(element).strip().replaceAll("\n(\\s*\n)+", "\n\n").replaceAll("(?m)^", "> "));
            default -> BLOCKS.contains(name) ? block(children(element).strip()) : children(element);
        };
    }

    private static String block(String text) {
        return text.isEmpty() ? "" : "\n\n" + text + "\n\n";
    }

    private static String wrap(String mark, String text) {
        return text.isBlank() ? text : mark + text.strip() + mark;
    }

    private static String list(Element list) {
        var result = new StringBuilder();
        var number = 1;
        for (var item : list.children()) {
            var marker = list.normalName().equals("ol") ? number++ + ". " : "- ";
            var text = children(item).strip().replaceAll("\n\\s*\n", "\n")
                    .replace("\n", "\n" + " ".repeat(marker.length()));
            result.append(result.isEmpty() ? "" : "\n").append(marker).append(text);
        }
        return result.toString();
    }

    private static String table(Element table) {
        var rows = new ArrayList<java.util.List<String>>();
        for (var row : table.select("tr")) {
            // the rows of a table inside a cell belong to that cell
            if (row.closest("table") == table) {
                rows.add(row.children().stream().map(cell -> Markdowns.line(children(cell))).toList());
            }
        }
        if (rows.isEmpty()) {
            return "";
        }
        var width = rows.stream().mapToInt(java.util.List::size).max().orElse(1);
        var padded = rows.stream().map(row -> {
            var cells = new ArrayList<>(row);
            while (cells.size() < width) {
                cells.add("");
            }
            return (java.util.List<String>) cells;
        }).toList();
        return Markdowns.table(padded.getFirst(), padded.subList(1, padded.size()));
    }
}
