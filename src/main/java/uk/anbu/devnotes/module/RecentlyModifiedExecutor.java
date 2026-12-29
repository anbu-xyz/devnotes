package uk.anbu.devnotes.module;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import uk.anbu.devnotes.types.RecentlyModifiedList;
import uk.anbu.devnotes.types.RecentlyModifiedListEntry;
import uk.anbu.devnotes.util.DateTimeUtil;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Optional;
import java.util.PriorityQueue;

@Slf4j
@RequiredArgsConstructor
public class RecentlyModifiedExecutor {

    private final Path docsDir;

    public RecentlyModifiedList getResult() throws IOException {
        // Keep a bounded min-heap of size 20 based on last-modified time (ascending). This
        // ensures we only retain the 20 most-recently modified files while streaming the walk.
        final int MAX_RESULTS = 20;
        var extensionsToSearch = List.of("md");

        PriorityQueue<Item> heap = new PriorityQueue<>(Comparator.comparingLong(i -> i.lastModified));

        // the walk hands over each file's details with its name, so nothing is asked twice; this matters
        // where every question is a round trip, such as a WSL folder seen from Windows
        Files.walkFileTree(docsDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                return !dir.equals(docsDir) && isHidden(dir) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (!isHidden(file) && file.getFileName().toString().endsWith(".md")) {
                    lastModified(file, attrs).ifPresent(time ->
                            keep(heap, new Item(time, standardized(file)), MAX_RESULTS));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException {
                if (file.equals(docsDir)) {
                    throw e;
                }
                log.warn("Cannot read {}: {}", file, e.toString());
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                return e == null ? FileVisitResult.CONTINUE : visitFileFailed(dir, e);
            }
        });

        List<RecentlyModifiedListEntry> results = new ArrayList<>(heap.size());
        ArrayList<Item> items = new ArrayList<>(heap);
        items.sort(Comparator.comparingLong((Item i) -> i.lastModified).reversed());
        for (Item it : items) {
            long now = System.currentTimeMillis();
            Duration duration = Duration.ofMillis(now - it.lastModified);
            String human = DateTimeUtil.toHumanReadable(duration);
            results.add(new RecentlyModifiedListEntry(it.standardizedPath, human));
        }

        return new RecentlyModifiedList(extensionsToSearch, results);
    }

    private static boolean isHidden(Path path) {
        return path.getFileName().toString().startsWith(".");
    }

    /** Empty when the entry is not a file, such as a link to a folder or to nothing. */
    private static Optional<Long> lastModified(Path file, BasicFileAttributes attrs) {
        if (!attrs.isSymbolicLink()) {
            return Optional.of(attrs.lastModifiedTime().toMillis());
        }
        try {
            var target = Files.readAttributes(file, BasicFileAttributes.class);
            return target.isRegularFile() ? Optional.of(target.lastModifiedTime().toMillis()) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** The path under the docs folder, with forward slashes. */
    private String standardized(Path file) {
        return docsDir.relativize(file).toString().replace('\\', '/');
    }

    private static void keep(PriorityQueue<Item> heap, Item item, int maxResults) {
        heap.add(item);
        if (heap.size() > maxResults) {
            heap.poll();
        }
    }

    private record Item(long lastModified, String standardizedPath) {
    }
}
