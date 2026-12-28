package uk.anbu.devnotes.mdtransform;

import lombok.extern.slf4j.Slf4j;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.ins.InsExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Code;
import org.commonmark.node.CustomBlock;
import org.commonmark.node.CustomNode;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.IndentedCodeBlock;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import uk.anbu.devnotes.mdtransform.tag.SymbolTransformer;
import uk.anbu.devnotes.mdtransform.tag.WikiLinkTransformer;
import uk.anbu.devnotes.mdtransform.tag.WikiPageIndex;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites a page's source as plain Markdown. Only the parts that are this application's own are
 * replaced: the fenced blocks with a handler, and the tags in ordinary text. Everything else is kept
 * as written, and what is generated is not looked at again.
 */
@Slf4j
public class MarkdownTransform {

    private static final Pattern RED = Pattern.compile("\\[red](.*?)\\[/red]");

    private static final Pattern LIST_ITEM = Pattern.compile("^[ \t>]*([-*+]|\\d+[.)])\\s");

    private final List<? extends MarkdownHandler> handlers;
    private final WikiPageIndex pages;

    public MarkdownTransform(List<? extends MarkdownHandler> handlers, WikiPageIndex pages) {
        this.handlers = List.copyOf(handlers);
        this.pages = pages;
    }

    /** Replaces the handlers' blocks only, leaving tags as written. */
    public static MarkdownTransform blocksOnly(List<? extends MarkdownHandler> handlers) {
        return new MarkdownTransform(handlers, null);
    }

    /** A part of the source that is not ordinary text; {@code replacement} is null to keep it. */
    private record Part(int start, int end, String replacement) {
    }

    public String apply(String markdown) {
        var source = markdown.replace("\r\n", "\n");
        var parts = parts(source);
        parts.sort(Comparator.comparingInt(Part::start));
        var result = new StringBuilder();
        var copied = 0;
        for (var part : parts) {
            // a part inside one already copied, such as code within a link
            if (part.start() < copied) {
                continue;
            }
            result.append(tags(source.substring(copied, part.start())));
            result.append(part.replacement() != null ? part.replacement()
                    : source.substring(part.start(), part.end()));
            copied = part.end();
        }
        return result.append(tags(source.substring(copied))).toString();
    }

    private List<Part> parts(String source) {
        var parser = Parser.builder()
                .extensions(List.of(TablesExtension.create(), StrikethroughExtension.create(),
                        InsExtension.create(), YamlFrontMatterExtension.create()))
                .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
                .build();
        var parts = new ArrayList<Part>();
        parser.parse(source).accept(new AbstractVisitor() {
            @Override
            public void visit(FencedCodeBlock block) {
                add(parts, source, block);
            }

            @Override
            public void visit(IndentedCodeBlock block) {
                keep(parts, block);
            }

            @Override
            public void visit(Code code) {
                keep(parts, code);
            }

            @Override
            public void visit(HtmlBlock html) {
                keep(parts, html);
            }

            @Override
            public void visit(HtmlInline html) {
                keep(parts, html);
            }

            @Override
            public void visit(Link link) {
                keep(parts, link);
            }

            @Override
            public void visit(Image image) {
                keep(parts, image);
            }

            @Override
            public void visit(CustomBlock block) {
                if (block.getClass().getSimpleName().startsWith("YamlFrontMatter")) {
                    keep(parts, block);
                } else {
                    visitChildren(block);
                }
            }

            @Override
            public void visit(CustomNode node) {
                visitChildren(node);
            }
        });
        return parts;
    }

    private static void keep(List<Part> parts, Node node) {
        var spans = node.getSourceSpans();
        if (!spans.isEmpty()) {
            var last = spans.getLast();
            parts.add(new Part(spans.getFirst().getInputIndex(), last.getInputIndex() + last.getLength(), null));
        }
    }

    private void add(List<Part> parts, String source, FencedCodeBlock block) {
        var spans = block.getSourceSpans();
        var handler = handlers.stream().filter(h -> h.handles(block.getInfo())).findFirst().orElse(null);
        var generated = handler == null ? null : generate(handler, block);
        if (generated == null || spans.isEmpty()) {
            keep(parts, block);
            return;
        }
        var start = spans.getFirst().getInputIndex();
        while (source.charAt(start) != '`' && source.charAt(start) != '~') {
            start++;
        }
        var end = spans.getLast().getInputIndex() + spans.getLast().getLength();
        parts.add(new Part(start, end, place(source, start, end, generated)));
    }

    private static String generate(MarkdownHandler handler, FencedCodeBlock block) {
        try {
            return handler.markdown(block).orElse(null);
        } catch (Exception e) {
            // the source is not shown, as it may hold what the handler would have left out
            log.error("Error writing {} block as Markdown", handler.type(), e);
            return "_The " + handler.type() + " block could not be read: " + Markdowns.line(e.getMessage()) + "_";
        }
    }

    /** Fits the generated lines into the lists and quotes around the block they replace. */
    private static String place(String source, int start, int end, String generated) {
        var lineStart = source.lastIndexOf('\n', start) + 1;
        var lead = source.substring(lineStart, start);
        var indent = lead.replaceAll("[^> \t]", " ");
        var blank = indent.stripTrailing();
        var placed = new StringBuilder();
        // a table needs a blank line before it, unless the block opens a list item or the page
        if (lead.equals(indent) && lineStart > 0 && !isBlank(line(source, lineStart - 1))) {
            placed.append('\n').append(indent);
        }
        var lines = generated.split("\n", -1);
        placed.append(lines[0]);
        for (var i = 1; i < lines.length; i++) {
            placed.append('\n').append(lines[i].isEmpty() ? blank : indent + lines[i]);
        }
        // a new list item ends a table by itself, and a blank line there would space the list out
        if (end + 1 < source.length() && !isBlank(line(source, end + 1))
                && !LIST_ITEM.matcher(line(source, end + 1)).find()) {
            placed.append('\n').append(blank);
        }
        return placed.toString();
    }

    private static String line(String source, int index) {
        var start = source.lastIndexOf('\n', index - 1) + 1;
        var end = source.indexOf('\n', index);
        return source.substring(start, end < 0 ? source.length() : end);
    }

    private static boolean isBlank(String line) {
        return line.replace(">", "").isBlank();
    }

    private String tags(String text) {
        if (pages == null) {
            return text;
        }
        var result = RED.matcher(text).replaceAll("**$1**");
        result = SymbolTransformer.replace(result);
        return WikiLinkTransformer.asMarkdown(result, pages);
    }
}
