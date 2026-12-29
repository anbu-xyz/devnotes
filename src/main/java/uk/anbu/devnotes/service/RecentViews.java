package uk.anbu.devnotes.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.anbu.devnotes.types.RecentlyModifiedListEntry;
import uk.anbu.devnotes.util.ConfigGitIgnore;
import uk.anbu.devnotes.util.DateTimeUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The pages opened in the viewer, latest first, kept in {@code config/recently-viewed.yaml}. All
 * reading and writing is done in turn on one thread, so that a page view does not wait for it and a
 * reader still sees every view recorded before it asked.
 */
@Slf4j
@Service
public class RecentViews {

    static final String FILE_NAME = "recently-viewed.yaml";
    private static final int SHOWN = 20;
    // more than are shown, so that deleted pages do not leave the list short
    private static final int KEPT = 2 * SHOWN;

    private final ConfigService configService;
    private final ObjectMapper yaml = new ObjectMapper(new YAMLFactory());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public RecentViews(ConfigService configService) {
        this.configService = configService;
    }

    private record View(String path, String viewedAt) {
    }

    /** @param path of the page under the docs folder, with forward slashes */
    public void record(String path) {
        executor.execute(() -> {
            try {
                save(path);
            } catch (Exception e) {
                log.warn("Could not record the view of {}: {}", path, e.getMessage());
            }
        });
    }

    /** The latest pages viewed that still exist. */
    public List<RecentlyModifiedListEntry> list() {
        return CompletableFuture.supplyAsync(() -> {
            var docs = Path.of(configService.getDocsDirectory());
            var now = Instant.now();
            return load(file()).stream()
                    .filter(view -> Files.isRegularFile(docs.resolve(view.path())))
                    .limit(SHOWN)
                    .map(view -> new RecentlyModifiedListEntry(view.path(), ago(view, now)))
                    .toList();
        }, executor).join();
    }

    @PreDestroy
    void close() throws InterruptedException {
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);
    }

    private void save(String path) throws IOException {
        var file = file();
        var views = new ArrayList<View>();
        views.add(new View(path, Instant.now().toString()));
        load(file).stream().filter(view -> !view.path().equals(path)).limit(KEPT - 1).forEach(views::add);
        Files.createDirectories(file.getParent());
        ConfigGitIgnore.add(file.getParent(), FILE_NAME);
        yaml.writeValue(file.toFile(), views);
    }

    private Path file() {
        return Path.of(configService.getDocsDirectory(), "config", FILE_NAME);
    }

    private List<View> load(Path file) {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            List<View> views = yaml.readValue(file.toFile(), new TypeReference<>() {
            });
            return views.stream().filter(view -> view != null && view.path() != null).toList();
        } catch (IOException e) {
            log.warn("Cannot read {}, starting the list again: {}", file, e.getMessage());
            return List.of();
        }
    }

    private static String ago(View view, Instant now) {
        try {
            return DateTimeUtil.toHumanReadable(Duration.between(Instant.parse(view.viewedAt()), now));
        } catch (DateTimeParseException | NullPointerException e) {
            return "";
        }
    }
}
