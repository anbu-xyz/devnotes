package uk.anbu.devnotes.mdtransform.tag;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Finds the page a {@code [[name]]} refers to. Names are matched ignoring case against the pages found
 * in the docs folder, so a link can never lead outside it. The folder is read on first use only.
 */
@Slf4j
public class WikiPageIndex {

    /** @param page path from the docs folder; @param otherMatches further pages with the same file name */
    public record Target(String page, boolean exists, List<String> otherMatches) {
    }

    private static final Comparator<String> SHORTEST_FIRST = Comparator
            .<String>comparingLong(page -> page.chars().filter(c -> c == '/').count())
            .thenComparingInt(String::length)
            .thenComparing(Comparator.naturalOrder());

    private final Path docsDirectory;
    private final String currentFolder;
    private List<String> pages;

    public WikiPageIndex(Path docsDirectory, String currentFile) {
        this.docsDirectory = docsDirectory;
        var current = currentFile.replace('\\', '/').replaceFirst("^/+", "");
        this.currentFolder = current.substring(0, current.lastIndexOf('/') + 1);
    }

    /** The same pages, as seen from another page. The folder is not read again. */
    public WikiPageIndex forPage(String file) {
        var index = new WikiPageIndex(docsDirectory, file);
        index.pages = pages();
        return index;
    }

    /** Empty when the name cannot be a page, for example when it contains {@code ..}. */
    public Optional<Target> resolve(String name) {
        var path = name.strip().replace('\\', '/').replaceFirst("^/+", "");
        if (path.isEmpty() || path.endsWith("/") || path.contains(":")
                || List.of(path.split("/")).contains("..")) {
            return Optional.empty();
        }
        var wanted = path.toLowerCase().endsWith(".md") ? path : path + ".md";
        var bare = !wanted.contains("/");

        var direct = (bare ? find(currentFolder + wanted) : Optional.<String>empty())
                .or(() -> find(wanted));
        if (direct.isPresent()) {
            return Optional.of(new Target(direct.get(), true, List.of()));
        }
        if (bare) {
            var matches = pages().stream()
                    .filter(page -> page.substring(page.lastIndexOf('/') + 1).equalsIgnoreCase(wanted))
                    .sorted(SHORTEST_FIRST)
                    .toList();
            if (!matches.isEmpty()) {
                return Optional.of(new Target(matches.getFirst(), true, matches.subList(1, matches.size())));
            }
        }
        return Optional.of(new Target(bare ? currentFolder + wanted : wanted, false, List.of()));
    }

    private Optional<String> find(String page) {
        // an exact match wins over one that differs in case only
        return pages().stream().filter(page::equals).findFirst()
                .or(() -> pages().stream().filter(page::equalsIgnoreCase).sorted().findFirst());
    }

    /** Every page, as a path from the docs folder. */
    public List<String> pages() {
        if (pages == null) {
            pages = scan();
        }
        return pages;
    }

    private List<String> scan() {
        var found = new ArrayList<String>();
        try {
            Files.walkFileTree(docsDirectory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    var skip = !dir.equals(docsDirectory)
                            && (dir.getFileName().toString().startsWith(".")
                            || dir.getFileName().toString().equals("node_modules"));
                    return skip ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (file.getFileName().toString().toLowerCase().endsWith(".md")) {
                        found.add(docsDirectory.relativize(file).toString().replace('\\', '/'));
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    log.warn("Skipping {} while looking for linked pages: {}", file, e.getMessage());
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("Unable to look for linked pages in {}", docsDirectory, e);
        }
        return found;
    }
}
