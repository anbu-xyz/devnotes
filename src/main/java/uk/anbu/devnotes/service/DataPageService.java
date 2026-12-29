package uk.anbu.devnotes.service;

import uk.anbu.devnotes.markdown.RestHeaders;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import uk.anbu.devnotes.markdown.FrontMatterParser;
import uk.anbu.devnotes.markdown.code.DataBlockTranslator;
import uk.anbu.devnotes.markdown.code.datablock.DataBlocks;
import uk.anbu.devnotes.markdown.code.datablock.DataBlocks.DataBlock;
import uk.anbu.devnotes.markdown.code.datablock.DataResult;
import uk.anbu.devnotes.mdtransform.block.ParameterRegistry;
import uk.anbu.devnotes.markdown.code.datablock.QueryParameters;
import uk.anbu.devnotes.types.FrontMatter;
import uk.anbu.devnotes.types.MarkdownFile;
import uk.anbu.devnotes.util.DocsPaths;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The pages a user has opted in to agent access with {@code agent: true} in their front matter.
 * Only the queries written in those pages can be run; a caller supplies parameter values.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataPageService {

    private final ConfigService configService;
    private final ExchangeRateService exchangeRateService;

    public record PageSummary(String path, String title, String description, List<String> tags,
                              List<String> blocks) {
    }

    /** @param source "parameter-block" or "data-block", or null when the caller has to supply a value */
    public record Parameter(String name, String type, Object defaultValue, String source, boolean required) {
    }

    public record Block(String name, String description, String datasource, String query,
                        List<Parameter> parameters, String error) {
    }

    public record Page(String path, String title, String description, List<String> tags, String content,
                       List<Block> blocks) {
    }

    /** @param currency set when the page converts the column's values to this currency */
    public record Column(String name, String type, String currency) {
    }

    /**
     * @param rows    values, with currency columns converted
     * @param display the same cells as text, formatted as on the page
     */
    public record Results(String path, String block, Map<String, Object> parameters, List<Column> columns,
                          List<List<Object>> rows, List<List<String>> display, String fetchedAt,
                          boolean truncated) {
    }

    private record Source(String path, MarkdownFile file, String content, FrontMatter frontMatter) {
    }

    public List<PageSummary> pages(String tag, String text) {
        var root = Path.of(configService.getDocsDirectory());
        var needle = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        var found = new ArrayList<PageSummary>();
        for (var file : markdownFiles(root)) {
            var path = root.relativize(file).toString().replace('\\', '/');
            source(root, path).ifPresent(page -> {
                var tags = tags(page.frontMatter());
                if (tag != null && !tag.isBlank() && tags.stream().noneMatch(t -> t.equalsIgnoreCase(tag.strip()))) {
                    return;
                }
                var searched = path + "\n" + String.join(" ", tags) + "\n" + RestHeaders.strip(page.content());
                if (!searched.toLowerCase(Locale.ROOT).contains(needle)) {
                    return;
                }
                found.add(new PageSummary(path, page.frontMatter().title(), page.frontMatter().description(),
                        tags, blocks(page, Map.of()).stream().map(DataBlock::name).toList()));
            });
        }
        found.sort(Comparator.comparing(PageSummary::path));
        return found;
    }

    public Page page(String path) {
        var page = requirePage(path);
        var blocks = blocks(page, Map.of()).stream().map(this::describe).toList();
        return new Page(page.path(), page.frontMatter().title(), page.frontMatter().description(),
                tags(page.frontMatter()), page.content(), blocks);
    }

    /** The rows saved for the block with its default values, if it has run. Nothing is run. */
    public Optional<Results> savedResults(String path, String blockName) {
        return results(path, blockName, Map.of(), false, false);
    }

    /**
     * The page as it is sent to a caller. {@link #page} keeps the source as written, which is what is
     * changed and saved.
     */
    public static Page shared(Page page) {
        return new Page(page.path(), page.title(), page.description(), page.tags(),
                RestHeaders.strip(page.content()), page.blocks());
    }

    public Results results(String path, String blockName, Map<String, Object> supplied, boolean refresh) {
        return results(path, blockName, supplied, refresh, true).orElseThrow();
    }

    private Optional<Results> results(String path, String blockName, Map<String, Object> supplied,
                                      boolean refresh, boolean mayRun) {
        var page = requirePage(path);
        var values = new LinkedHashMap<String, Object>();
        if (supplied != null) {
            supplied.forEach((name, value) -> {
                if (value != null) {
                    values.put(name, value);
                }
            });
        }
        var block = blocks(page, values).stream()
                .filter(b -> b.name().equals(blockName))
                .findFirst()
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "No data block named " + blockName));
        var config = block.config();
        if (config == null) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "The block cannot be read: " + block.error());
        }
        if (isBlank(config.getSource()) || isBlank(config.getQuery())) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "The block needs both a source and a query");
        }
        var datasource = config.getSource().substring(config.getSource().lastIndexOf('/') + 1);
        if (configService.getDataSourceConfig(datasource) == null) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "Datasource not configured: " + datasource);
        }

        var names = QueryParameters.names(config.getQuery());
        checkSupplied(block, names, values);
        var effective = QueryParameters.values(config, block.sharedParams());
        var missing = names.stream().filter(name -> !effective.containsKey(name)).toList();
        if (!missing.isEmpty()) {
            throw failure(HttpStatus.BAD_REQUEST, "No value for: " + String.join(", ", missing));
        }
        var used = new LinkedHashMap<String, Object>();
        names.forEach(name -> used.put(name, effective.get(name)));

        var translator = new DataBlockTranslator(configService::getDataSourceConfig, configService,
                new ParameterRegistry(), exchangeRateService);
        var cached = refresh ? Optional.<DataResult>empty()
                : translator.cached(config, page.file(), block.sharedParams());
        if (cached.isEmpty() && !mayRun) {
            return Optional.empty();
        }
        var result = cached.orElseGet(() -> {
            if (translator.lockedDatasource(config).isPresent()) {
                throw failure(HttpStatus.LOCKED, "Datasource " + datasource
                        + " has an encrypted password. Enter the encryption key in the app first.");
            }
            try {
                return translator.fetch(config, page.file(), block.sharedParams(), true, true);
            } catch (Exception e) {
                log.warn("Query of {} in {} failed", block.name(), page.path(), e);
                throw failure(HttpStatus.BAD_GATEWAY, "Query failed: " + e.getMessage());
            }
        });
        return Optional.of(results(page.path(), block, used, result));
    }

    private static Results results(String path, DataBlock block, Map<String, Object> parameters,
                                   DataResult result) {
        var formats = block.config().getColumnFormats();
        var columns = result.columns().stream().map(column -> {
            var currency = DataBlockTranslator.resolveTargetCurrency(column.name()).orElse(null);
            return new Column(column.name(), currency == null ? column.type() : "decimal", currency);
        }).toList();
        var rows = new ArrayList<List<Object>>();
        var display = new ArrayList<List<String>>();
        for (var row : result.toRows()) {
            var values = new ArrayList<>();
            var texts = new ArrayList<String>();
            for (var column : columns) {
                var value = row.get(column.name());
                texts.add(DataBlockTranslator.rowCell(column.name(), row, formats).text());
                if (value instanceof DataResult.BlobSize) {
                    values.add(value.toString());
                } else if (column.currency() != null && value != null) {
                    // a value that cannot be converted stays as written
                    values.add(DataBlockTranslator.convertCurrencyValue(value.toString(), column.currency())
                            .<Object>map(amount -> amount).orElse(value));
                } else {
                    values.add(value);
                }
            }
            rows.add(values);
            display.add(texts);
        }
        return new Results(path, block.name(), parameters, columns, rows, display, result.fetchedAt(),
                result.truncated());
    }

    private static void checkSupplied(DataBlock block, java.util.Set<String> names, Map<String, Object> values) {
        values.forEach((name, value) -> {
            if (!names.contains(name)) {
                throw failure(HttpStatus.BAD_REQUEST, "Unknown parameter: " + name + ". The query uses: "
                        + (names.isEmpty() ? "none" : String.join(", ", names)));
            }
            var items = value instanceof List<?> list ? list : List.of(value);
            if (items.isEmpty() || items.stream().anyMatch(item -> item == null
                    || item instanceof Map<?, ?> || item instanceof List<?>)) {
                throw failure(HttpStatus.BAD_REQUEST, "Parameter " + name + " needs a value or a list of values");
            }
            try {
                QueryParameters.coerce(value, QueryParameters.declaredType(block.config(), name));
            } catch (IllegalArgumentException e) {
                throw failure(HttpStatus.BAD_REQUEST, "Parameter " + name + ": " + e.getMessage());
            }
        });
    }

    private Block describe(DataBlock block) {
        var config = block.config();
        if (config == null) {
            return new Block(block.name(), null, null, null, List.of(), block.error());
        }
        var parameters = new ArrayList<Parameter>();
        if (config.getQuery() != null) {
            for (var name : QueryParameters.names(config.getQuery())) {
                var type = QueryParameters.declaredType(config, name);
                var local = config.getParameters() == null ? null : config.getParameters().get(name);
                if (block.sharedParams().containsKey(name)) {
                    parameters.add(new Parameter(name, type, block.sharedParams().get(name),
                            "parameter-block", false));
                } else if (local != null) {
                    parameters.add(new Parameter(name, type, local.getValue(), "data-block", false));
                } else {
                    parameters.add(new Parameter(name, type, null, null, true));
                }
            }
        }
        return new Block(block.name(), config.getDescription(), config.getSource(), config.getQuery(),
                parameters, null);
    }

    private static List<DataBlock> blocks(Source page, Map<String, Object> overrides) {
        return DataBlocks.read(parse(page.content()), overrides);
    }

    private static Node parse(String content) {
        return Parser.builder().extensions(List.of(YamlFrontMatterExtension.create())).build().parse(content);
    }

    private Source requirePage(String path) {
        if (isBlank(path)) {
            throw failure(HttpStatus.BAD_REQUEST, "path is required");
        }
        return source(Path.of(configService.getDocsDirectory()), path)
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "No data page at " + path));
    }

    /** Empty unless the path is a markdown file in the docs folder that is opted in. */
    private static Optional<Source> source(Path root, String path) {
        var file = DocsPaths.resolve(root, path);
        if (!path.toLowerCase(Locale.ROOT).endsWith(".md") || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            var content = Files.readString(file);
            var frontMatter = FrontMatterParser.parseText(content);
            var agent = frontMatter.extra().get("agent");
            if (agent == null || agent.isEmpty() || !"true".equalsIgnoreCase(agent.getFirst().strip())) {
                return Optional.empty();
            }
            return Optional.of(new Source(path, new MarkdownFile(root, path), content, frontMatter));
        } catch (IOException e) {
            log.warn("Cannot read {}", file, e);
            return Optional.empty();
        }
    }

    /** Tags may be written as a YAML block list or inline, as {@code [a, b]}. */
    private static List<String> tags(FrontMatter frontMatter) {
        return frontMatter.tags().stream()
                .flatMap(tag -> tag.startsWith("[") && tag.endsWith("]")
                        ? Arrays.stream(tag.substring(1, tag.length() - 1).split(","))
                        : java.util.stream.Stream.of(tag))
                .map(String::strip)
                .filter(tag -> !tag.isEmpty())
                .toList();
    }

    private static List<Path> markdownFiles(Path root) {
        var files = new ArrayList<Path>();
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    var hidden = !dir.equals(root) && dir.getFileName().toString().startsWith(".");
                    return hidden ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md")) {
                        files.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    log.warn("Cannot read {}", file, e);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new IllegalStateException("Cannot list the docs folder", e);
        }
        return files;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static ResponseStatusException failure(HttpStatus status, String reason) {
        return new ResponseStatusException(status, reason);
    }
}
