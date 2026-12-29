package uk.anbu.devnotes.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import uk.anbu.devnotes.module.RecentlyModifiedExecutor;
import uk.anbu.devnotes.types.RecentlyModifiedList;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * The recently changed pages. Finding them means looking at every file, so the last result is kept
 * for showing at once, and callers who ask while a scan is running share it.
 */
@Slf4j
@Service
public class RecentFiles {

    private final ConfigService configService;
    private final Executor executor;

    private volatile RecentlyModifiedList last;
    private CompletableFuture<RecentlyModifiedList> running;

    @Autowired
    public RecentFiles(ConfigService configService) {
        this(configService, Thread::startVirtualThread);
    }

    RecentFiles(ConfigService configService, Executor executor) {
        this.configService = configService;
        this.executor = executor;
    }

    /** The result of the latest finished scan, if there has been one. It may be out of date. */
    public Optional<RecentlyModifiedList> last() {
        return Optional.ofNullable(last);
    }

    /** Scans now, or waits for the scan already running. */
    public RecentlyModifiedList fresh() {
        return scan().join();
    }

    /** Scans in the background at startup, so that the first visit has something to show. */
    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        scan().exceptionally(e -> {
            log.warn("Could not look for recently changed files: {}", e.getMessage());
            return null;
        });
    }

    private synchronized CompletableFuture<RecentlyModifiedList> scan() {
        if (running == null || running.isDone()) {
            var docsDirectory = Path.of(configService.getDocsDirectory());
            running = CompletableFuture.supplyAsync(() -> {
                try {
                    var result = new RecentlyModifiedExecutor(docsDirectory).getResult();
                    last = result;
                    return result;
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }, executor);
        }
        return running;
    }
}
