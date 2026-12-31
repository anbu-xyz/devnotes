package uk.anbu.devnotes.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.FencedCodeBlock;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import uk.anbu.devnotes.markdown.HtmlToMarkdown;
import uk.anbu.devnotes.markdown.code.DatabaseMetadataBlockTranslator;
import uk.anbu.devnotes.markdown.code.RestBlockTranslator;
import uk.anbu.devnotes.markdown.code.restblock.RestCodeblockConfig;
import uk.anbu.devnotes.markdown.code.restblock.RestResult;
import uk.anbu.devnotes.mdtransform.MarkdownHandler;
import uk.anbu.devnotes.mdtransform.MarkdownTransform;
import uk.anbu.devnotes.mdtransform.Markdowns;
import uk.anbu.devnotes.mdtransform.block.ExcalidrawBlockTranslator;
import uk.anbu.devnotes.mdtransform.block.ParameterBlockTranslator;
import uk.anbu.devnotes.mdtransform.block.ParameterRegistry;
import uk.anbu.devnotes.mdtransform.block.TodoBlockTranslator;
import uk.anbu.devnotes.mdtransform.tag.WikiPageIndex;
import uk.anbu.devnotes.module.GroovyRenderer;
import uk.anbu.devnotes.types.MarkdownFile;
import uk.anbu.devnotes.util.DocsPaths;
import uk.anbu.devnotes.util.FileBasedCache;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A page opted in to agent access, as plain Markdown with its data. Scripts are never run; queries and
 * GET requests run only when the caller asks.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PageMarkdownService {

    static final int ROWS_SHOWN = 100;

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());

    public enum Refresh {
        NONE, MISSING, ALL
    }

    private final DataPageService dataPageService;
    private final ConfigService configService;

    public String markdown(String path, Refresh refresh) {
        // rejects a page that is not opted in
        var page = dataPageService.page(path);
        var root = Path.of(configService.getDocsDirectory());
        var file = new MarkdownFile(root, page.path());
        List<MarkdownHandler> handlers = List.of(
                data(page, refresh),
                rest(file, refresh),
                groovy(file),
                new ParameterBlockTranslator(new ParameterRegistry()),
                new ExcalidrawBlockTranslator(name -> DocsPaths.resolve(root, name)),
                new DatabaseMetadataBlockTranslator(),
                new TodoBlockTranslator());
        return new MarkdownTransform(handlers, new WikiPageIndex(root, page.path())).apply(page.content());
    }

    private static MarkdownHandler handler(String type, Function<FencedCodeBlock, String> markdown) {
        return new MarkdownHandler() {
            @Override
            public String type() {
                return type;
            }

            @Override
            public Optional<String> markdown(FencedCodeBlock block) {
                return Optional.of(markdown.apply(block));
            }
        };
    }

    private MarkdownHandler data(DataPageService.Page page, Refresh refresh) {
        // the handler is called for the page's data blocks in order
        Iterator<DataPageService.Block> blocks = page.blocks().iterator();
        return handler("data", fence -> data(page.path(), blocks.next(), refresh));
    }

    private String data(String path, DataPageService.Block block, Refresh refresh) {
        var text = new StringBuilder("**Data: ").append(block.name()).append("**");
        if (block.error() != null) {
            return text.append("\n\n_The block cannot be read: ").append(Markdowns.line(block.error()))
                    .append('_').toString();
        }
        if (block.datasource() != null) {
            text.append(", datasource ").append(block.datasource());
        }
        if (block.description() != null) {
            text.append("\n\n").append(block.description().strip());
        }
        if (block.query() != null) {
            text.append("\n\n").append(Markdowns.fence("sql", block.query()));
        }

        DataPageService.Results results = null;
        String note = null;
        try {
            results = dataPageService.savedResults(path, block.name()).orElse(null);
            if (refresh == Refresh.ALL || (refresh == Refresh.MISSING && results == null)) {
                if (readOnly(block.datasource())) {
                    results = dataPageService.results(path, block.name(), Map.of(), true);
                } else {
                    note = "Not run: the datasource is not read only.";
                }
            }
        } catch (ResponseStatusException e) {
            note = e.getReason();
        }

        if (note != null) {
            text.append("\n\n_").append(Markdowns.line(note)).append('_');
        }
        if (results == null) {
            return text.append("\n\n_No saved results: not yet run._").toString();
        }
        if (!results.parameters().isEmpty()) {
            text.append("\n\nParameters: ").append(results.parameters().entrySet().stream()
                    .map(e -> e.getKey() + " = " + e.getValue()).collect(Collectors.joining(", ")));
        }
        var headers = results.columns().stream().map(DataPageService.Column::name).toList();
        return text.append(table(headers, results.display(), results.fetchedAt(), results.truncated())).toString();
    }

    private boolean readOnly(String source) {
        if (source == null) {
            return false;
        }
        var config = configService.getDataSourceConfig(source.substring(source.lastIndexOf('/') + 1));
        return config != null && config.readOnly();
    }

    private static String table(List<String> headers, List<List<String>> rows, String fetchedAt, boolean truncated) {
        var total = rows.size() + (rows.size() == 1 ? " row" : " rows");
        var text = new StringBuilder("\n\nFetched ").append(fetchedAt).append(", ").append(total);
        if (rows.size() > ROWS_SHOWN) {
            text.append(", showing the first ").append(ROWS_SHOWN);
        }
        if (truncated) {
            text.append(" (the row limit cut the result off)");
        }
        text.append('.');
        if (!headers.isEmpty()) {
            text.append("\n\n").append(Markdowns.table(headers,
                    rows.subList(0, Math.min(rows.size(), ROWS_SHOWN))));
        }
        return text.toString();
    }

    /** The block's headers and body are left out, as they may hold credentials. */
    private MarkdownHandler rest(MarkdownFile file, Refresh refresh) {
        return handler("rest", fence -> {
            RestCodeblockConfig config;
            try {
                config = YAML.readValue(fence.getLiteral(), RestCodeblockConfig.class);
            } catch (JsonProcessingException e) {
                // the parser's message can quote the source
                return "_A REST block that cannot be read._";
            }
            if (config.getUrl() == null || config.getUrl().isBlank()) {
                return "_A REST block with no url._";
            }
            var method = config.getMethod() == null ? "GET" : config.getMethod().toUpperCase();
            var text = new StringBuilder("**REST: ").append(method).append(' ').append(config.getUrl()).append("**");
            var translator = new RestBlockTranslator();
            var result = translator.savedResult(file, config.checksum()).orElse(null);
            if (refresh == Refresh.ALL || (refresh == Refresh.MISSING && result == null)) {
                if (method.equals("GET")) {
                    try {
                        result = translator.refresh(config, file);
                    } catch (RestBlockTranslator.RestBlockException e) {
                        text.append("\n\n_").append(Markdowns.line(e.getMessage())).append('_');
                    }
                } else {
                    text.append("\n\n_Not run: only GET requests are run from here._");
                }
            }
            if (result == null) {
                return text.append("\n\n_No saved results: not yet run._").toString();
            }
            return text.append(restTable(config, result)).toString();
        });
    }

    private static String restTable(RestCodeblockConfig config, RestResult result) {
        var options = config.getOptions();
        List<String> columns = options != null && options.getColumns() != null && !options.getColumns().isEmpty()
                ? options.getColumns()
                : result.rows().isEmpty() ? List.of() : List.copyOf(result.rows().getFirst().keySet());
        var rows = result.rows().stream()
                .map(row -> columns.stream().map(column -> value(row.get(column))).toList())
                .toList();
        return table(columns, rows, result.fetchedAt(), false);
    }

    private static String value(Object value) {
        if (value instanceof Map<?, ?> || value instanceof List<?>) {
            try {
                return JSON.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                return String.valueOf(value);
            }
        }
        return value == null ? "(null)" : value.toString();
    }

    private static MarkdownHandler groovy(MarkdownFile file) {
        return handler("groovy-exec", fence -> {
            var script = fence.getLiteral();
            var saved = GroovyRenderer.savedOutput(script, FileBasedCache.generateCacheFileName(file, script));
            if (saved.isEmpty()) {
                return GroovyRenderer.savesOutput(script)
                        ? "_Groovy script output: not yet run._"
                        : "_Groovy script whose output is not saved._";
            }
            var output = saved.get().output();
            return switch (saved.get().type()) {
                case "html", "markup" -> HtmlToMarkdown.convert(output);
                case "csv-table", "csv-table-with-header" -> csv(output,
                        saved.get().type().endsWith("with-header"));
                default -> Markdowns.fence("text", output);
            };
        });
    }

    /** Split as the page splits it. */
    private static String csv(String output, boolean hasHeader) {
        var rows = new ArrayList<List<String>>();
        output.lines().forEach(line -> rows.add(Arrays.asList(line.split(","))));
        if (rows.isEmpty()) {
            return "_No output._";
        }
        var width = rows.stream().mapToInt(List::size).max().orElse(1);
        var headers = hasHeader ? rows.removeFirst()
                : java.util.stream.IntStream.rangeClosed(1, width).mapToObj(i -> "Column " + i).toList();
        return Markdowns.table(headers, rows);
    }
}
