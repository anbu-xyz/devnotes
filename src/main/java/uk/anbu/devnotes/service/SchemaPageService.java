package uk.anbu.devnotes.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import uk.anbu.devnotes.markdown.FrontMatterParser;
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaBlocks;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaDiff;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaReader;
import uk.anbu.devnotes.util.DocsPaths;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pages that document a logical schema, such as {@code database/instrument.md}. One page serves every
 * environment: its front matter lists the datasource and real schema of each as {@code sources}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SchemaPageService {

    public static final String FOLDER = "database";
    public static final String TYPE = "database-schema";
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,99}");

    private final ConfigService configService;
    private final EditLockService editLockService;

    public record Source(String datasource, String schema) {
    }

    public record PageSummary(String name, String path, List<Source> sources, List<String> tables) {
    }

    public record Page(String name, String path, List<Source> sources, List<DatabaseMetadataConfig> tables) {
    }

    public record Diff(String name, Source source, boolean inSync, List<String> addedTables,
                       List<String> removedTables, List<SchemaDiff.TableDiff> changedTables) {
    }

    /** What someone wrote about a table or column that a sync removed; column is null for a table. */
    public record Removed(String table, String column, String description, Map<String, String> values) {
    }

    public record SyncResult(Diff applied, List<Removed> removedDescriptions) {
    }

    public record ColumnNotes(String description, Map<String, String> values) {
    }

    public record TableNotes(String description, Map<String, ColumnNotes> columns) {
    }

    private record Loaded(String name, Path file, String content, List<Source> sources,
                          List<SchemaBlocks.Located> blocks) {
    }

    public List<String> datasources() {
        return configService.getDataSources().keySet().stream().sorted().toList();
    }

    public List<String> schemas(String datasource) {
        return query(datasource, SchemaReader::schemas);
    }

    public List<PageSummary> pages() {
        var folder = Path.of(configService.getDocsDirectory()).resolve(FOLDER);
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        var pages = new ArrayList<PageSummary>();
        try (var files = Files.list(folder)) {
            for (var file : files.filter(f -> f.getFileName().toString().endsWith(".md")).sorted().toList()) {
                var content = Files.readString(file);
                if (!isSchemaPage(content)) {
                    continue;
                }
                var name = file.getFileName().toString().replaceFirst("\\.md$", "");
                List<String> tables;
                try {
                    tables = SchemaBlocks.find(content).stream().map(b -> b.config().getTable().getName()).toList();
                } catch (IllegalArgumentException e) {
                    log.warn("Cannot read the blocks of {}: {}", file, e.getMessage());
                    tables = List.of();
                }
                pages.add(new PageSummary(name, path(name), sources(content), tables));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return pages;
    }

    public Page page(String name, String table) {
        var page = load(name);
        var tables = page.blocks().stream().map(SchemaBlocks.Located::config)
                .filter(c -> table == null || table.isBlank() || c.getTable().getName().equalsIgnoreCase(table))
                .toList();
        if (table != null && !table.isBlank() && tables.isEmpty()) {
            throw failure(HttpStatus.NOT_FOUND, "No table " + table + " on the page " + name);
        }
        return new Page(page.name(), path(page.name()), page.sources(), tables);
    }

    public synchronized Page create(String name, String datasource, String schema) {
        var file = file(name);
        var source = source(datasource, schema);
        if (Files.exists(file)) {
            throw failure(HttpStatus.CONFLICT, path(name) + " already exists");
        }
        var tables = read(source);
        var lines = new ArrayList<String>();
        lines.add("---");
        lines.add("type: " + TYPE);
        lines.add("schema: " + name);
        lines.add("sources:");
        lines.add("  - " + source.datasource() + "/" + source.schema());
        lines.add("---");
        lines.add("");
        lines.add("# " + name + " schema");
        for (var table : tables) {
            lines.add("");
            lines.addAll(SchemaBlocks.write(table));
        }
        lines.add("");
        write(name, file, String.join("\n", lines));
        return page(name, null);
    }

    public synchronized Page addSource(String name, String datasource, String schema) {
        var page = load(name);
        var source = source(datasource, schema);
        // fails when the schema is not there
        query(source.datasource(), connection -> requireSchema(connection, source));
        if (!page.sources().contains(source)) {
            var lines = SchemaBlocks.lines(page.content());
            var at = lines.indexOf("sources:");
            if (at < 0) {
                throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "The front matter has no 'sources:' list");
            }
            do {
                at++;
            } while (at < lines.size() && lines.get(at).stripLeading().startsWith("- "));
            lines.add(at, "  - " + source.datasource() + "/" + source.schema());
            write(name, page.file(), join(page.content(), lines));
        }
        return page(name, null);
    }

    public Diff diff(String name, String datasource, String schema) {
        var page = load(name);
        var source = recorded(page, datasource, schema);
        return diff(page, source, byName(read(source)));
    }

    public synchronized SyncResult sync(String name, String datasource, String schema) {
        var page = load(name);
        var source = recorded(page, datasource, schema);
        var live = byName(read(source));
        var diff = diff(page, source, live);
        if (diff.inSync()) {
            return new SyncResult(diff, List.of());
        }

        var documented = new LinkedHashMap<String, SchemaBlocks.Located>();
        page.blocks().forEach(b -> documented.putIfAbsent(key(b.config()), b));
        var removed = new ArrayList<Removed>();
        var lines = SchemaBlocks.lines(page.content());
        // new tables take the primary source, like the others
        var primary = page.sources().getFirst();

        // from the bottom up, so that the line numbers above stay right
        var edits = new ArrayList<Edit>();
        documented.forEach((table, block) -> {
            var actual = live.get(table);
            if (actual == null) {
                noteRemoved(removed, block.config(), null);
                edits.add(new Edit(block.firstLine(), block.lastLine() + 1, List.of()));
            } else {
                var difference = SchemaDiff.compare(block.config(), actual);
                if (!difference.isEmpty()) {
                    noteRemoved(removed, block.config(), difference.removedColumns());
                    edits.add(new Edit(block.firstLine(), block.lastLine() + 1,
                            indented(SchemaBlocks.write(SchemaDiff.merge(block.config(), actual)), block.indent())));
                }
            }
        });
        live.forEach((table, actual) -> {
            if (documented.containsKey(table)) {
                return;
            }
            actual.getTable().setDatasource(primary.datasource());
            actual.getTable().setSchema(primary.schema());
            var block = new ArrayList<>(SchemaBlocks.write(actual));
            var next = page.blocks().stream()
                    .filter(b -> key(b.config()).compareTo(table) > 0)
                    .findFirst();
            if (next.isPresent()) {
                block.add("");
                edits.add(new Edit(next.get().firstLine(), next.get().firstLine(), block));
            } else {
                var end = page.blocks().isEmpty() ? lines.size() : page.blocks().getLast().lastLine() + 1;
                block.addFirst("");
                edits.add(new Edit(end, end, block));
            }
        });

        // the sort is stable, so tables added at one place stay in name order once applied backwards
        var ordered = new ArrayList<>(edits.reversed());
        ordered.sort(Comparator.comparingInt(Edit::from).reversed()
                .thenComparing(e -> e.to() - e.from(), Comparator.reverseOrder()));
        for (var edit : ordered) {
            var range = lines.subList(edit.from(), edit.to());
            range.clear();
            range.addAll(edit.replacement());
        }
        write(name, page.file(), join(page.content(), lines));
        return new SyncResult(diff, removed);
    }

    private record Edit(int from, int to, List<String> replacement) {
    }

    public synchronized DatabaseMetadataConfig annotate(String name, String table, TableNotes notes) {
        var page = load(name);
        var block = page.blocks().stream()
                .filter(b -> b.config().getTable().getName().equalsIgnoreCase(table))
                .findFirst()
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "No table " + table + " on the page " + name));
        var config = block.config();
        if (notes.description() != null) {
            config.getTable().setDescription(blankToNull(notes.description()));
        }
        if (notes.columns() != null) {
            notes.columns().forEach((columnName, note) -> {
                var column = config.getColumns().entrySet().stream()
                        .filter(c -> c.getKey().equalsIgnoreCase(columnName))
                        .map(Map.Entry::getValue)
                        .findFirst()
                        .orElseThrow(() -> failure(HttpStatus.BAD_REQUEST, "No column " + columnName));
                if (note != null && note.description() != null) {
                    column.setDescription(blankToNull(note.description()));
                }
                if (note != null && note.values() != null) {
                    column.setValues(note.values().isEmpty() ? null : note.values());
                }
            });
        }
        var lines = SchemaBlocks.lines(page.content());
        var range = lines.subList(block.firstLine(), block.lastLine() + 1);
        range.clear();
        range.addAll(indented(SchemaBlocks.write(config), block.indent()));
        write(name, page.file(), join(page.content(), lines));
        return config;
    }

    /** Whether the content is a page this service maintains. */
    public static boolean isSchemaPage(String content) {
        return TYPE.equals(FrontMatterParser.parseText(content).type());
    }

    private Diff diff(Loaded page, Source source, Map<String, DatabaseMetadataConfig> live) {
        var documented = new LinkedHashMap<String, DatabaseMetadataConfig>();
        page.blocks().forEach(b -> documented.putIfAbsent(key(b.config()), b.config()));
        var added = live.keySet().stream().filter(t -> !documented.containsKey(t)).toList();
        var removed = documented.keySet().stream().filter(t -> !live.containsKey(t)).toList();
        var changed = documented.entrySet().stream()
                .filter(e -> live.containsKey(e.getKey()))
                .map(e -> SchemaDiff.compare(e.getValue(), live.get(e.getKey())))
                .filter(d -> !d.isEmpty())
                .toList();
        return new Diff(page.name(), source, added.isEmpty() && removed.isEmpty() && changed.isEmpty(),
                added, removed, changed);
    }

    private static void noteRemoved(List<Removed> removed, DatabaseMetadataConfig config, List<String> columns) {
        var table = config.getTable().getName();
        if (columns == null && config.getTable().getDescription() != null) {
            removed.add(new Removed(table, null, config.getTable().getDescription(), null));
        }
        config.getColumns().forEach((name, column) -> {
            var gone = columns == null || columns.contains(name.toLowerCase(Locale.ROOT));
            if (gone && column != null && (column.getDescription() != null || column.getValues() != null)) {
                removed.add(new Removed(table, name, column.getDescription(), column.getValues()));
            }
        });
    }

    private static List<String> indented(List<String> lines, String indent) {
        // a list marker before the first fence stays on that line only
        var rest = " ".repeat(indent.length());
        var result = new ArrayList<String>(lines.size());
        for (var i = 0; i < lines.size(); i++) {
            result.add((i == 0 ? indent : rest) + lines.get(i));
        }
        return result;
    }

    private static Map<String, DatabaseMetadataConfig> byName(List<DatabaseMetadataConfig> tables) {
        var result = new LinkedHashMap<String, DatabaseMetadataConfig>();
        tables.forEach(t -> result.put(key(t), t));
        return result;
    }

    private static String key(DatabaseMetadataConfig config) {
        return config.getTable().getName().toLowerCase(Locale.ROOT);
    }

    private Loaded load(String name) {
        var file = file(name);
        if (!Files.isRegularFile(file)) {
            throw failure(HttpStatus.NOT_FOUND, "No schema page named " + name);
        }
        try {
            var content = Files.readString(file);
            if (!isSchemaPage(content)) {
                throw failure(HttpStatus.NOT_FOUND, path(name) + " is not a " + TYPE + " page");
            }
            return new Loaded(name, file, content, sources(content), SchemaBlocks.find(content));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (IllegalArgumentException e) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        }
    }

    private static List<Source> sources(String content) {
        return FrontMatterParser.parseText(content).extra().getOrDefault("sources", List.of()).stream()
                .filter(s -> s.indexOf('/') > 0)
                .map(s -> new Source(s.substring(0, s.indexOf('/')).strip(), s.substring(s.indexOf('/') + 1).strip()))
                .toList();
    }

    /** The source on the page for that datasource; the schema is needed only when there are several. */
    private static Source recorded(Loaded page, String datasource, String schema) {
        if (isBlank(datasource)) {
            throw failure(HttpStatus.BAD_REQUEST, "datasource is required");
        }
        var matches = page.sources().stream()
                .filter(s -> s.datasource().equals(datasource))
                .filter(s -> isBlank(schema) || s.schema().equals(schema))
                .toList();
        if (matches.size() != 1) {
            var known = page.sources().stream().map(s -> s.datasource() + "/" + s.schema()).toList();
            throw failure(HttpStatus.BAD_REQUEST, (matches.isEmpty() ? "No such source on the page."
                    : "Say which schema.") + " The page has: " + String.join(", ", known));
        }
        return matches.getFirst();
    }

    private static Source source(String datasource, String schema) {
        if (isBlank(datasource) || isBlank(schema)) {
            throw failure(HttpStatus.BAD_REQUEST, "datasource and schema are both required");
        }
        if (datasource.contains("/") || (datasource + schema).chars().anyMatch(Character::isISOControl)
                || !schema.equals(schema.strip())) {
            throw failure(HttpStatus.BAD_REQUEST, "Not a usable datasource or schema name");
        }
        return new Source(datasource, schema);
    }

    private List<DatabaseMetadataConfig> read(Source source) {
        return query(source.datasource(), connection -> {
            requireSchema(connection, source);
            return SchemaReader.read(connection, source.datasource(), source.schema(), null);
        });
    }

    private static Void requireSchema(Connection connection, Source source) throws SQLException {
        var schemas = SchemaReader.schemas(connection);
        if (!schemas.contains(source.schema())) {
            throw failure(HttpStatus.NOT_FOUND, "No schema " + source.schema() + " in " + source.datasource()
                    + ". It has: " + String.join(", ", schemas));
        }
        return null;
    }

    private <T> T query(String datasource, DatasourceConnections.Work<T, SQLException> work) {
        var config = configService.getDataSourceConfig(datasource);
        if (config == null) {
            throw failure(HttpStatus.NOT_FOUND, "Datasource not configured: " + datasource);
        }
        if (EncryptionService.isEncrypted(config.password()) && !configService.isEncryptionKeySet()) {
            throw failure(HttpStatus.LOCKED, "Datasource " + datasource
                    + " has an encrypted password. Enter the encryption key in the app first.");
        }
        try {
            return DatasourceConnections.run(config, true, work);
        } catch (SQLException e) {
            log.warn("Reading the metadata of {} failed", datasource, e);
            throw failure(HttpStatus.BAD_GATEWAY, "Database error: " + e.getMessage());
        }
    }

    private static String path(String name) {
        return FOLDER + "/" + name + ".md";
    }

    private Path file(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw failure(HttpStatus.BAD_REQUEST,
                    "A name is letters, digits, '.', '_' and '-', starting with a letter or digit");
        }
        return DocsPaths.resolveEntry(Path.of(configService.getDocsDirectory()), FOLDER, name + ".md");
    }

    private void write(String name, Path file, String content) {
        if (editLockService.isLocked(path(name))) {
            throw failure(HttpStatus.CONFLICT, path(name) + " is open in the editor. Try again when it is closed.");
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Joins the lines with the line break the page already uses. */
    private static String join(String original, List<String> lines) {
        return String.join(original.contains("\r\n") ? "\r\n" : "\n", lines);
    }

    private static String blankToNull(String value) {
        return value.isBlank() ? null : value.strip();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static ResponseStatusException failure(HttpStatus status, String reason) {
        return new ResponseStatusException(status, reason);
    }
}
