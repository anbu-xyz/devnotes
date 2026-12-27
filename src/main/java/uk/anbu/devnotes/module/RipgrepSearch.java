package uk.anbu.devnotes.module;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import uk.anbu.devnotes.types.SearchMatch;
import uk.anbu.devnotes.types.SearchMatch.Segment;
import uk.anbu.devnotes.types.SearchResult;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Searches markdown files by running {@code rg --json}. */
@RequiredArgsConstructor
class RipgrepSearch {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_LINES_PER_FILE = 5;
    private static final int CONTEXT_CHARS = 100;
    private static final int TIMEOUT_SECONDS = 30;

    private final Path executable;

    /**
     * Looks only at the PATH entries, so an rg binary in the working directory is never picked up.
     */
    static Optional<Path> findOnPath() {
        var path = System.getenv("PATH");
        if (path == null) {
            return Optional.empty();
        }
        var name = System.getProperty("os.name").startsWith("Windows") ? "rg.exe" : "rg";
        return Arrays.stream(path.split(Pattern.quote(File.pathSeparator)))
                .filter(dir -> !dir.isBlank() && !dir.contains("\""))
                .map(dir -> Path.of(dir, name))
                .filter(candidate -> Files.isRegularFile(candidate) && Files.isExecutable(candidate))
                .findFirst();
    }

    /**
     * In plain mode a file is a result only if it contains every word; in regex mode
     * {@code patterns} holds the single expression.
     */
    List<SearchResult> search(Path docsDirectory, Path searchRoot, List<String> patterns,
                              boolean caseSensitive, boolean regex) throws IOException {
        var command = new ArrayList<>(List.of(executable.toString(),
                "--json", "--no-config", "--no-ignore", "--hidden", "--crlf", "--glob", "*.md",
                caseSensitive ? "--case-sensitive" : "--ignore-case"));
        if (!regex) {
            command.add("--fixed-strings");
        }
        patterns.forEach(pattern -> command.addAll(List.of("-e", pattern)));
        command.add("--");
        command.add(searchRoot.toString());

        var process = new ProcessBuilder(command)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        var watchdog = CompletableFuture.runAsync(process::destroyForcibly,
                CompletableFuture.delayedExecutor(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        try {
            process.getOutputStream().close();
            var files = new LinkedHashMap<String, FileMatches>();
            try (var reader = process.inputReader(StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    collect(MAPPER.readTree(line), patterns, caseSensitive, regex, files);
                }
            }
            int exitCode = process.waitFor();
            // 0 = matches found, 1 = no matches, anything else is a failure
            if (exitCode != 0 && exitCode != 1) {
                throw new IOException("rg failed with exit code " + exitCode);
            }
            return toResults(docsDirectory, files, regex ? 0 : patterns.size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running rg", e);
        } finally {
            watchdog.cancel(false);
            process.destroy();
        }
    }

    private static void collect(JsonNode message, List<String> patterns, boolean caseSensitive,
                                boolean regex, Map<String, FileMatches> files) {
        if (!"match".equals(message.path("type").asText())) {
            return;
        }
        var data = message.path("data");
        var file = files.computeIfAbsent(new String(bytes(data.path("path")), StandardCharsets.UTF_8),
                key -> new FileMatches());
        var line = bytes(data.path("lines"));

        if (!regex) {
            // rg reports lines containing any of the words, so record which ones were seen
            var text = new String(line, StandardCharsets.UTF_8);
            var haystack = caseSensitive ? text : text.toLowerCase();
            patterns.stream()
                    .filter(word -> haystack.contains(caseSensitive ? word : word.toLowerCase()))
                    .forEach(file.wordsFound::add);
        }

        if (file.matches.size() < MAX_LINES_PER_FILE) {
            file.matches.add(toMatch(data.path("line_number").asLong(), line, data.path("submatches")));
        } else {
            file.hidden++;
        }
    }

    /** rg sends "text" for valid UTF-8 and base64 encoded "bytes" otherwise. */
    private static byte[] bytes(JsonNode node) {
        return node.has("text")
                ? node.get("text").asText().getBytes(StandardCharsets.UTF_8)
                : Base64.getDecoder().decode(node.path("bytes").asText());
    }

    /** Submatch offsets are byte offsets into the line. Long lines are clipped around the matches. */
    private static SearchMatch toMatch(long lineNumber, byte[] line, JsonNode submatches) {
        int length = line.length;
        while (length > 0 && (line[length - 1] == '\n' || line[length - 1] == '\r')) {
            length--;
        }
        var segments = new ArrayList<Segment>();
        int position = 0;
        for (JsonNode submatch : submatches) {
            int start = Math.min(submatch.path("start").asInt(), length);
            int end = Math.min(submatch.path("end").asInt(), length);
            var before = text(line, position, start);
            if (segments.isEmpty()) {
                before = keepEnd(before);
            } else if (before.length() > 2 * CONTEXT_CHARS) {
                before = keepStart(before) + keepEnd(before);
            }
            addSegment(segments, before, false);
            addSegment(segments, text(line, start, end), true);
            position = end;
        }
        addSegment(segments, keepStart(text(line, position, length)), false);
        return new SearchMatch(lineNumber, segments);
    }

    private static String text(byte[] line, int start, int end) {
        return new String(line, start, end - start, StandardCharsets.UTF_8);
    }

    private static String keepStart(String text) {
        return text.length() > CONTEXT_CHARS ? text.substring(0, CONTEXT_CHARS) + "..." : text;
    }

    private static String keepEnd(String text) {
        return text.length() > CONTEXT_CHARS ? "..." + text.substring(text.length() - CONTEXT_CHARS) : text;
    }

    private static void addSegment(List<Segment> segments, String text, boolean highlighted) {
        if (!text.isEmpty()) {
            segments.add(new Segment(text, highlighted));
        }
    }

    private static List<SearchResult> toResults(Path docsDirectory, Map<String, FileMatches> files,
                                                int requiredWords) {
        var docsUri = docsDirectory.toFile().toURI();
        return files.entrySet().stream()
                .filter(entry -> entry.getValue().wordsFound.size() >= requiredWords)
                .map(entry -> {
                    var matches = entry.getValue().matches;
                    var relativePath = docsUri.relativize(new File(entry.getKey()).toURI()).getPath();
                    return new SearchResult(relativePath, preview(matches), matches, entry.getValue().hidden);
                })
                .sorted(Comparator.comparing(SearchResult::fileName))
                .toList();
    }

    private static String preview(List<SearchMatch> matches) {
        var preview = new StringBuilder();
        for (var match : matches) {
            match.segments().forEach(segment -> preview.append(segment.text()));
            preview.append('\n');
        }
        return preview.append("...\n").toString();
    }

    private static final class FileMatches {
        private final List<SearchMatch> matches = new ArrayList<>();
        private final java.util.Set<String> wordsFound = new java.util.HashSet<>();
        private int hidden;
    }
}
