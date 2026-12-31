package uk.anbu.devnotes.service;

import lombok.extern.slf4j.Slf4j;
import uk.anbu.devnotes.module.RunningGit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;

/**
 * Git's {@code index.lock}, which stays behind when a process crashes, and the marker the app keeps
 * while it commits, which tells whether such a lock is its own.
 */
@Slf4j
class StaleGitLock {

    private static final String MARKER = "devnotes-autocommit";
    private static final Duration STALE_AFTER = Duration.ofMinutes(30);
    private static final Duration OWN_LOCK_WITHIN = Duration.ofMinutes(5);
    // file times are not exact on every file system
    private static final Duration TIME_SLACK = Duration.ofSeconds(2);

    private final RunningGit runningGit;
    private final Path folder;
    private final Path lock;
    private final Path marker;

    StaleGitLock(RunningGit runningGit, Path folder, Path gitDirectory, Path index) {
        this.runningGit = runningGit;
        this.folder = folder;
        this.lock = index.resolveSibling(index.getFileName() + ".lock");
        this.marker = gitDirectory.resolve(MARKER);
    }

    void mark() throws IOException {
        var app = ProcessHandle.current();
        Files.writeString(marker, app.pid() + " " + startOf(app), StandardCharsets.UTF_8);
    }

    void unmark() throws IOException {
        Files.deleteIfExists(marker);
    }

    /** Removes a lock that is no longer in use. False while there is a lock that has to stay. */
    boolean clear() throws IOException {
        FileTime changed;
        try {
            changed = Files.getLastModifiedTime(lock);
        } catch (NoSuchFileException e) {
            return true;
        }
        var age = Duration.between(changed.toInstant(), Instant.now());
        var ours = false;
        if (Files.exists(marker)) {
            if (isMarkingAppRunning()) {
                log.info("Not committing: another copy of the app is committing ({})", lock);
                return false;
            }
            var sinceMarker = Duration.between(Files.getLastModifiedTime(marker).toInstant(), changed.toInstant());
            ours = sinceMarker.compareTo(TIME_SLACK.negated()) >= 0 && sinceMarker.compareTo(OWN_LOCK_WITHIN) <= 0;
        }
        if (!ours && age.compareTo(STALE_AFTER) < 0) {
            log.info("Not committing: {} is {} minutes old, and is removed at {}",
                    lock, age.toMinutes(), STALE_AFTER.toMinutes());
            return false;
        }
        try {
            var user = runningGit.using(folder);
            if (user.isPresent()) {
                log.warn("Not committing: keeping {}, as {}", lock, user.get());
                return false;
            }
        } catch (IOException e) {
            log.warn("Not committing: keeping {}, as running git commands cannot be checked", lock, e);
            return false;
        }
        // the check takes a while, in which the lock may have been replaced
        if (!Files.exists(lock) || !Files.getLastModifiedTime(lock).equals(changed)) {
            return false;
        }
        Files.delete(lock);
        unmark();
        log.warn("Removed {}, last changed {}, left behind by {}", lock, changed,
                ours ? "this app stopping during a commit" : "another process");
        return true;
    }

    private boolean isMarkingAppRunning() throws IOException {
        var words = Files.readString(marker, StandardCharsets.UTF_8).strip().split(" ", 2);
        if (words.length < 2 || !words[0].matches("\\d{1,18}")) {
            return false;
        }
        return ProcessHandle.of(Long.parseLong(words[0]))
                .filter(app -> startOf(app).equals(words[1]))
                .isPresent();
    }

    private static String startOf(ProcessHandle process) {
        return process.info().startInstant().map(Instant::toString).orElse("unknown");
    }
}
