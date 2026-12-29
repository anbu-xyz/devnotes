package uk.anbu.devnotes.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.ext.front.matter.YamlFrontMatterBlock;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.ins.InsExtension;
import org.commonmark.node.*;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import org.springframework.stereotype.Service;
import uk.anbu.devnotes.mdtransform.tag.WikiPageIndex;
import uk.anbu.devnotes.util.DocsPaths;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;

/** Finds the links between pages that lead nowhere or could mean several pages, and rewrites one at a time. */
@Slf4j
@Service
@RequiredArgsConstructor
public class LinkAuditService {

    private static final Pattern WIKI_LINK = Pattern.compile("\\[\\[([^\\[\\]\\r\\n]+)]]");
    /** Text the page view does not look for links in. */
    private static final Pattern TAGGED = Pattern.compile("(?s)\\[(red|groovy)].*?\\[/\\1]");
    private static final Pattern SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*");
    private static final int SUGGESTIONS = 3;

    private final ConfigService configService;
    private final EditLockService editLockService;

    public enum Action { RETARGET, REMOVE }

    /**
     * @param start    position of the link in the file, which with {@code version} identifies it
     * @param missing  the page or file the link would lead to, when it does not exist
     * @param matches  for an ambiguous link, every page the name could mean, the one in use first
     */
    public record Finding(String page, int line, int start, String version, String link,
                          String missing, List<String> matches, List<String> suggestions) {
        public String pageUrl() {
            return url(page);
        }

        public String missingUrl() {
            return url(missing);
        }

        public boolean canCreate() {
            return missing != null && missing.toLowerCase().endsWith(".md");
        }

        private static String url(String file) {
            return "/markdown?filename=" + URLEncoder.encode(file, StandardCharsets.UTF_8);
        }
    }

    public record Report(List<Finding> broken, List<Finding> ambiguous, List<String> unlinked, List<String> pages) {
    }

    /** What a fix would put in place of the link. */
    public record Change(String before, String after) {
    }

    private record Found(int start, int end, String text, boolean wiki, boolean inTable,
                         String name, String label, String title) {
    }

    private record Resolved(String page, boolean exists, List<String> matches) {
    }

    public Report audit() throws IOException {
        var docs = docs();
        var index = new WikiPageIndex(docs, "");
        var pages = index.pages().stream().sorted().toList();
        var broken = new ArrayList<Finding>();
        var ambiguous = new ArrayList<Finding>();
        var linked = new HashSet<String>();

        for (var page : pages) {
            String source;
            try {
                source = Files.readString(docs.resolve(page));
            } catch (IOException e) {
                log.warn("Unable to check the links in {}: {}", page, e.toString());
                continue;
            }
            var version = version(source);
            var here = index.forPage(page);
            for (var found : links(source)) {
                var resolved = resolve(found, here, docs);
                if (resolved == null) {
                    continue;
                }
                if (resolved.exists() && !resolved.page().equals(page)) {
                    linked.add(resolved.page());
                }
                if (resolved.exists() && resolved.matches().isEmpty()) {
                    continue;
                }
                var line = (int) source.substring(0, found.start()).chars().filter(c -> c == '\n').count() + 1;
                var finding = new Finding(page, line, found.start(), version, found.text(),
                        resolved.exists() ? null : resolved.page(), resolved.matches(),
                        resolved.exists() ? List.of() : similar(resolved.page(), pages));
                (resolved.exists() ? ambiguous : broken).add(finding);
            }
        }

        var unlinked = pages.stream()
                .filter(page -> !linked.contains(page) && !page.equalsIgnoreCase("index.md"))
                .toList();
        return new Report(broken, ambiguous, unlinked, pages);
    }

    /** What {@link #apply} would do, without writing anything. */
    public Change preview(String page, int start, String version, Action action, String target) throws IOException {
        return prepare(page, start, version, action, target).change();
    }

    /** Rewrites one link. Everything else in the file is left as it is. */
    public synchronized Change apply(String page, int start, String version, Action action, String target)
            throws IOException {
        var fix = prepare(page, start, version, action, target);
        if (editLockService.isLocked(page)) {
            throw new IllegalStateException(page + " is open in the editor. Close it there first.");
        }
        Files.writeString(fix.file(), fix.content());
        log.info("Changed a link in {}: {} -> {}", page, fix.change().before(), fix.change().after());
        return fix.change();
    }

    private record Fix(Path file, String content, Change change) {
    }

    private Fix prepare(String page, int start, String version, Action action, String target) throws IOException {
        var docs = docs();
        var index = new WikiPageIndex(docs, "");
        if (!index.pages().contains(page)) {
            throw new IllegalArgumentException("No page " + page);
        }
        var file = DocsPaths.resolveEntry(docs, page);
        var source = Files.readString(file);
        if (!version(source).equals(version)) {
            throw new IllegalStateException(page + " has changed since it was checked. Reload this page.");
        }
        var here = index.forPage(page);
        var found = links(source).stream().filter(link -> link.start() == start).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("There is no link there"));
        var replacement = action == Action.REMOVE ? shown(found) : retargeted(found, here, docs, target);
        var content = source.substring(0, found.start()) + replacement + source.substring(found.end());
        return new Fix(file, content, new Change(found.text(), replacement));
    }

    private static String shown(Found found) {
        if (!found.wiki()) {
            return found.label();
        }
        return found.label() != null ? found.label() : found.name().strip();
    }

    private static String retargeted(Found found, WikiPageIndex here, Path docs, String target) {
        var wanted = here.resolve(target == null ? "" : target)
                .filter(WikiPageIndex.Target::exists)
                .map(WikiPageIndex.Target::page)
                // a chosen page is given from the docs folder, which wins over a namesake beside this page
                .map(page -> here.pages().contains(target) ? target : page)
                .orElseThrow(() -> new IllegalArgumentException("No page named " + target));
        if (!found.wiki()) {
            var destination = wanted.contains(" ") || wanted.contains("(") ? "<" + wanted + ">" : wanted;
            var title = found.title() == null ? "" : " \"" + found.title().replace("\"", "\\\"") + "\"";
            return "[" + found.label() + "](" + destination + title + ")";
        }
        var name = wanted.substring(0, wanted.length() - ".md".length());
        if (!here.resolve(name).map(t -> t.page().equals(wanted)).orElse(false)) {
            throw new IllegalArgumentException(
                    "[[" + name + "]] would lead to the page of that name beside this one. Move or rename one.");
        }
        var label = found.label();
        // a link that worked keeps reading as it did; a broken name is not worth keeping
        if (label == null && here.resolve(found.name()).map(WikiPageIndex.Target::exists).orElse(false)) {
            label = found.name().strip();
        }
        return "[[" + name + (label == null ? "" : (found.inTable() ? "\\|" : "|") + label) + "]]";
    }

    /** Null when the link is not one to check. */
    private static Resolved resolve(Found found, WikiPageIndex here, Path docs) {
        if (found.wiki()) {
            return here.resolve(found.name()).map(target -> {
                var matches = new ArrayList<String>();
                if (!target.otherMatches().isEmpty()) {
                    matches.add(target.page());
                    matches.addAll(target.otherMatches());
                }
                return new Resolved(target.page(), target.exists(), matches);
            }).orElse(null);
        }
        var destination = found.name().replaceFirst("#.*$", "");
        if (destination.isEmpty() || SCHEME.matcher(destination).matches()) {
            return null;
        }
        // as the page view opens it: from the docs folder, whichever page the link is on
        var path = destination.replaceFirst("^[/\\\\]+", "");
        try {
            var file = DocsPaths.resolve(docs, path);
            var relative = docs.relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
            return new Resolved(relative, Files.exists(file), List.of());
        } catch (InvalidPathException | DocsPaths.OutsideDocsException e) {
            return new Resolved(path, false, List.of());
        }
    }

    private static List<Found> links(String source) {
        var parser = Parser.builder()
                .extensions(List.of(TablesExtension.create(), StrikethroughExtension.create(),
                        InsExtension.create(), YamlFrontMatterExtension.create()))
                .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
                .build();
        var skipped = new ArrayList<int[]>();
        var tables = new ArrayList<int[]>();
        var found = new ArrayList<Found>();
        parser.parse(source).accept(new AbstractVisitor() {
            @Override
            public void visit(FencedCodeBlock block) {
                add(skipped, block);
            }

            @Override
            public void visit(IndentedCodeBlock block) {
                add(skipped, block);
            }

            @Override
            public void visit(Code code) {
                add(skipped, code);
            }

            @Override
            public void visit(HtmlBlock html) {
                add(skipped, html);
            }

            @Override
            public void visit(HtmlInline html) {
                add(skipped, html);
            }

            @Override
            public void visit(Image image) {
                add(skipped, image);
            }

            @Override
            public void visit(Link link) {
                var range = range(link);
                if (range == null) {
                    return;
                }
                skipped.add(range);
                var from = link.getFirstChild() == null ? null : range(link.getFirstChild());
                var to = link.getLastChild() == null ? null : range(link.getLastChild());
                var label = from == null || to == null ? "" : source.substring(from[0], to[1]);
                found.add(new Found(range[0], range[1], source.substring(range[0], range[1]), false, false,
                        link.getDestination(), label, link.getTitle()));
            }

            @Override
            public void visit(CustomBlock block) {
                if (block instanceof YamlFrontMatterBlock) {
                    add(skipped, block);
                    return;
                }
                if (block instanceof TableBlock) {
                    add(tables, block);
                }
                visitChildren(block);
            }
        });
        var tagged = TAGGED.matcher(source);
        while (tagged.find()) {
            skipped.add(new int[]{tagged.start(), tagged.end()});
        }

        var wiki = WIKI_LINK.matcher(source);
        while (wiki.find()) {
            var start = wiki.start();
            var end = wiki.end();
            if (skipped.stream().anyMatch(range -> start < range[1] && end > range[0])) {
                continue;
            }
            // a table cell writes the separator as \|
            var parts = wiki.group(1).split("\\\\?\\|", 2);
            var label = parts.length > 1 && !parts[1].isBlank() ? parts[1].strip() : null;
            var inTable = tables.stream().anyMatch(range -> start >= range[0] && start < range[1]);
            found.add(new Found(start, end, wiki.group(), true, inTable, parts[0], label, null));
        }
        found.sort(Comparator.comparingInt(Found::start));
        return found;
    }

    private static int[] range(Node node) {
        var spans = node.getSourceSpans();
        if (spans.isEmpty()) {
            return null;
        }
        var last = spans.getLast();
        return new int[]{spans.getFirst().getInputIndex(), last.getInputIndex() + last.getLength()};
    }

    private static void add(List<int[]> ranges, Node node) {
        var range = range(node);
        if (range != null) {
            ranges.add(range);
        }
    }

    /** Pages whose file name is a few typing mistakes from the missing one, or contains it. */
    private static List<String> similar(String missing, List<String> pages) {
        var wanted = baseName(missing);
        var allowed = Math.max(2, wanted.length() / 3);
        record Scored(String page, int distance) {
        }
        return pages.stream()
                .map(page -> {
                    var name = baseName(page);
                    var contains = Math.min(name.length(), wanted.length()) >= 4
                            && (name.contains(wanted) || wanted.contains(name));
                    return new Scored(page, contains ? Math.min(allowed, distance(wanted, name)) : distance(wanted, name));
                })
                .filter(scored -> scored.distance() <= allowed
                        && scored.distance() < wanted.length())
                .sorted(Comparator.comparingInt(Scored::distance).thenComparing(Scored::page))
                .limit(SUGGESTIONS)
                .map(Scored::page)
                .toList();
    }

    private static String baseName(String path) {
        return path.substring(path.lastIndexOf('/') + 1).toLowerCase().replaceFirst("\\.md$", "");
    }

    /** Levenshtein distance. */
    private static int distance(String a, String b) {
        var previous = new int[b.length() + 1];
        Arrays.setAll(previous, i -> i);
        for (var i = 1; i <= a.length(); i++) {
            var current = new int[b.length() + 1];
            current[0] = i;
            for (var k = 1; k <= b.length(); k++) {
                var change = previous[k - 1] + (a.charAt(i - 1) == b.charAt(k - 1) ? 0 : 1);
                current[k] = Math.min(change, Math.min(previous[k], current[k - 1]) + 1);
            }
            previous = current;
        }
        return previous[b.length()];
    }

    private static String version(String content) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path docs() {
        return Path.of(configService.getDocsDirectory()).toAbsolutePath().normalize();
    }
}
