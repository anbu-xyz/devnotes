package uk.anbu.devnotes.markdown.code.datablock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.extern.slf4j.Slf4j;
import uk.anbu.devnotes.types.MarkdownFile;
import uk.anbu.devnotes.util.FileBasedCache;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Query results cached as JSON beside their page, in {@code <page>.<key>.data.output}. The key covers
 * what decides which rows are stored, so a change to how they are displayed keeps the cached rows.
 * Columns a block hides are never stored.
 */
@Slf4j
public final class DataResultStore {

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private DataResultStore() {
    }

    public static String key(YamlCodeblockConfig config, Map<String, Object> sharedParams, int rowLimit) {
        var parts = new LinkedHashMap<String, Object>();
        parts.put("source", config.getSource());
        parts.put("query", config.getQuery());
        parts.put("parameters", QueryParameters.values(config, sharedParams));
        var types = new LinkedHashMap<String, Object>();
        if (config.getParameters() != null) {
            config.getParameters().forEach((name, p) -> types.put(name, p == null ? null : p.getType()));
        }
        parts.put("types", types);
        parts.put("rowLimit", rowLimit);
        parts.put("excluded", config.getColumnsToExclude());
        parts.put("selected", config.getOptions() == null ? null : config.getOptions().getColumns());
        try {
            return FileBasedCache.generateHash(JSON.writeValueAsString(parts));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to compute cache key", e);
        }
    }

    public static Optional<DataResult> read(MarkdownFile page, String key) {
        if (page == null) {
            return Optional.empty();
        }
        try {
            var file = file(page, key);
            return Files.exists(file)
                    ? Optional.of(JSON.readValue(Files.readString(file), DataResult.class))
                    : Optional.empty();
        } catch (Exception e) {
            // the query is run again
            log.error("Error reading cached data for {}", page.fileName(), e);
            return Optional.empty();
        }
    }

    public static void write(MarkdownFile page, String key, DataResult result) {
        if (page == null) {
            return;
        }
        try {
            FileBasedCache.saveOutput(file(page, key), JSON.writeValueAsString(result));
        } catch (Exception e) {
            log.error("Error caching data for {}", page.fileName(), e);
        }
    }

    public static void delete(MarkdownFile page, String key) {
        if (page == null || key == null) {
            return;
        }
        try {
            Files.deleteIfExists(file(page, key));
        } catch (Exception e) {
            log.warn("Could not delete cached data {}", key, e);
        }
    }

    private static Path file(MarkdownFile page, String key) {
        var name = page.fullPath().getFileName().toString().replaceFirst("[.][^.]+$", "");
        return page.fullPath().getParent().resolve(name + "." + key + ".data.output");
    }
}
