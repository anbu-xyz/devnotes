package uk.anbu.devnotes.module;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Runs scripts with the Node.js that is installed. */
@Slf4j
@Component
public class NodeRunner {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_OUTPUT_BYTES = 1_000_000;

    private final Supplier<Optional<Path>> finder;
    private final Duration timeout;
    private final int maxOutputBytes;

    @Autowired
    public NodeRunner() {
        this(() -> findOnPath(System.getenv("PATH"),
                System.getProperty("os.name").startsWith("Windows") ? "node.exe" : "node"), TIMEOUT, MAX_OUTPUT_BYTES);
    }

    public NodeRunner(Supplier<Optional<Path>> finder, Duration timeout, int maxOutputBytes) {
        this.finder = finder;
        this.timeout = timeout;
        this.maxOutputBytes = maxOutputBytes;
    }

    /** What a run printed. A run that was stopped for taking too long has {@code timedOut}. */
    public record Result(String output, String errors, int exitCode, boolean timedOut, boolean truncated) {
    }

    /** The installed Node.js and its version. */
    public record Installation(Path executable, String version) {
    }

    /** Looks only at absolute PATH entries, so a node in the current folder is never picked up. */
    public static Optional<Path> findOnPath(String path, String name) {
        if (path == null) {
            return Optional.empty();
        }
        return Arrays.stream(path.split(Pattern.quote(File.pathSeparator)))
                .filter(dir -> !dir.isBlank() && !dir.contains("\""))
                .map(Path::of)
                .filter(Path::isAbsolute)
                .map(dir -> dir.resolve(name))
                .filter(candidate -> Files.isRegularFile(candidate) && Files.isExecutable(candidate))
                .findFirst();
    }

    /** Empty when there is no working {@code node} to be found. */
    public Optional<Installation> installation() {
        return finder.get().flatMap(node -> {
            try {
                var result = start(new ProcessBuilder(node.toString(), "--version"), "");
                return result.exitCode() == 0
                        ? Optional.of(new Installation(node, result.output().strip()))
                        : Optional.empty();
            } catch (IOException e) {
                log.warn("Cannot run {}", node, e);
                return Optional.empty();
            }
        });
    }

    /**
     * Runs the script in the given folder, from which {@code require} resolves.
     *
     * @throws IOException when there is no {@code node} or it cannot be started
     */
    public Result run(String script, Path folder) throws IOException {
        var node = finder.get().orElseThrow(() -> new IOException("Node.js was not found on the PATH"));
        return start(new ProcessBuilder(node.toString(), "-").directory(folder.toFile()), script);
    }

    private Result start(ProcessBuilder builder, String input) throws IOException {
        var process = builder.start();
        var output = new Capture(process.getInputStream());
        var errors = new Capture(process.getErrorStream());
        try {
            try (var stdin = process.getOutputStream()) {
                stdin.write(input.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                log.debug("The script was not read to its end", e);
            }
            var finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                stop(process);
            }
            // a child left running keeps the streams open, so do not wait for their end for ever
            output.await();
            errors.await();
            return new Result(output.text(), errors.text(), finished ? process.exitValue() : -1, !finished,
                    output.truncated() || errors.truncated());
        } catch (InterruptedException e) {
            stop(process);
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running the script", e);
        }
    }

    private static void stop(Process process) {
        var children = process.descendants().toList();
        process.destroyForcibly();
        children.forEach(ProcessHandle::destroyForcibly);
    }

    /** Collects a stream up to the limit, and reads on so that the process is not blocked. */
    private final class Capture {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final Thread reader;
        private boolean truncated;

        private Capture(InputStream stream) {
            reader = Thread.ofVirtual().start(() -> read(stream));
        }

        private void read(InputStream stream) {
            var buffer = new byte[8192];
            try (stream) {
                for (var count = stream.read(buffer); count >= 0; count = stream.read(buffer)) {
                    append(buffer, count);
                }
            } catch (IOException e) {
                log.debug("Output of the script could not be read", e);
            }
        }

        private synchronized void append(byte[] buffer, int count) {
            var kept = Math.min(count, maxOutputBytes - bytes.size());
            bytes.write(buffer, 0, kept);
            truncated |= kept < count;
        }

        private void await() throws InterruptedException {
            reader.join(Duration.ofSeconds(2));
        }

        private synchronized String text() {
            return bytes.toString(StandardCharsets.UTF_8);
        }

        private synchronized boolean truncated() {
            return truncated;
        }
    }
}
