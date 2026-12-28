package uk.anbu.devnotes.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import uk.anbu.devnotes.markdown.code.DataBlockTranslator;
import uk.anbu.devnotes.markdown.code.datablock.DataBlocks;
import uk.anbu.devnotes.markdown.code.datablock.DataBlocks.DataBlock;
import uk.anbu.devnotes.markdown.code.datablock.ParameterRegistry;
import uk.anbu.devnotes.markdown.code.datablock.QueryParameters;
import uk.anbu.devnotes.markdown.code.datablock.SelectQuery;
import uk.anbu.devnotes.types.MarkdownFile;
import uk.anbu.devnotes.util.DocsPaths;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Lets an agent create data pages and put queries in pages that are opted in. The agent gives the
 * parts and the markdown is written here, because a page's markdown can also run code. A query is
 * saved only when it is a single select, on a read-only datasource, that runs.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataPageAuthoringService {

    private static final Pattern BLOCK_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,63}");
    private static final Pattern PARAMETER_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern TAG = Pattern.compile("[\\p{L}\\p{N}_][\\p{L}\\p{N}_. -]*");
    private static final Pattern BACKTICKS = Pattern.compile("(?m)^\\s*(`{3,})");

    private final ConfigService configService;
    private final ExchangeRateService exchangeRateService;
    private final EditLockService editLockService;
    private final DataPageService dataPageService;

    public record ParameterValue(Object value, String type) {
    }

    /** A block to add, or the changes to one, where null leaves a part as it is. */
    public record BlockSpec(String heading, String name, String description, String datasource, String query,
                            Map<String, ParameterValue> parameters) {
    }

    public synchronized DataPageService.Page create(String path, String title, String description,
                                                    List<String> tags, List<BlockSpec> blocks) {
        var file = newPage(path);
        var lines = new ArrayList<String>();
        lines.add("---");
        if (!isBlank(description)) {
            lines.add("description: " + plain("description", description));
        }
        if (tags != null && !tags.isEmpty()) {
            lines.add("tags:");
            for (var tag : tags) {
                if (tag == null || !TAG.matcher(tag).matches()) {
                    throw failure(HttpStatus.BAD_REQUEST, "A tag is letters, digits, spaces, '.', '_' and '-'");
                }
                lines.add("  - " + tag);
            }
        }
        lines.add("agent: true");
        lines.add("---");
        lines.add("");
        lines.add("# " + plain("title", isBlank(title)
                ? file.getFileName().toString().replaceFirst("(?i)\\.md$", "") : title));
        var content = String.join("\n", lines) + "\n";
        var added = new ArrayList<String>();
        for (var spec : blocks == null ? List.<BlockSpec>of() : blocks) {
            content = append(content, spec);
            added.add(spec.name());
        }
        // every query has to run before there is a page
        for (var name : added) {
            run(path, content, name);
        }
        write(path, file, content);
        return dataPageService.page(path);
    }

    public synchronized DataPageService.Results add(String path, BlockSpec spec) {
        if (spec == null) {
            throw failure(HttpStatus.BAD_REQUEST, "A block is required");
        }
        var page = dataPageService.page(path);
        var content = append(page.content(), spec);
        run(path, content, spec.name());
        write(path, existing(path), content);
        return dataPageService.results(path, spec.name(), null, false);
    }

    public synchronized DataPageService.Results change(String path, String blockName, BlockSpec spec) {
        var content = dataPageService.page(path).content();
        var block = find(content, blockName);
        if (block.config() == null) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "The block cannot be read: " + block.error());
        }
        if (spec.heading() != null || spec.name() != null) {
            throw failure(HttpStatus.BAD_REQUEST, "A block's heading and name cannot be changed here");
        }
        Map<String, Object> yaml;
        try {
            yaml = mapper().readValue(block.fence().getLiteral(), new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (JsonProcessingException e) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "The block cannot be read: " + e.getOriginalMessage());
        }
        apply(yaml, spec);

        var lines = new ArrayList<>(List.of(content.split("\r?\n", -1)));
        var spans = block.fence().getSourceSpans();
        var first = spans.getFirst().getLineIndex();
        var prefix = lines.get(first).substring(0, spans.getFirst().getColumnIndex());
        // a quote mark is needed on every line; a list marker only on the first
        var rest = prefix.contains(">") ? prefix : " ".repeat(prefix.length());
        var replacement = fence(yaml);
        for (var i = 0; i < replacement.size(); i++) {
            replacement.set(i, (i == 0 ? prefix : rest) + replacement.get(i));
        }
        var range = lines.subList(first, spans.getLast().getLineIndex() + 1);
        range.clear();
        range.addAll(replacement);
        var changed = String.join(content.contains("\r\n") ? "\r\n" : "\n", lines);

        run(path, changed, blockName);
        write(path, existing(path), changed);
        return dataPageService.results(path, blockName, null, false);
    }

    /** The content with the block at its end. */
    private String append(String content, BlockSpec spec) {
        if (spec == null || isBlank(spec.name()) || !BLOCK_NAME.matcher(spec.name()).matches()
                || spec.name().matches("block-\\d+")) {
            throw failure(HttpStatus.BAD_REQUEST, "A block needs a name of letters, digits, '_' and '-', "
                    + "starting with a letter, other than block-N");
        }
        if (blocks(content).stream().anyMatch(b -> b.name().equals(spec.name()))) {
            throw failure(HttpStatus.CONFLICT, "The page already has a block named " + spec.name());
        }
        if (isBlank(spec.datasource()) || isBlank(spec.query())) {
            throw failure(HttpStatus.BAD_REQUEST, "A block needs a datasource and a query");
        }
        var yaml = new LinkedHashMap<String, Object>();
        yaml.put("name", spec.name());
        apply(yaml, spec);

        var newline = content.contains("\r\n") ? "\r\n" : "\n";
        var lines = new ArrayList<String>();
        if (!isBlank(spec.heading())) {
            lines.add("## " + plain("heading", spec.heading()));
            lines.add("");
        }
        lines.addAll(fence(yaml));
        var result = content.stripTrailing() + newline + newline + String.join(newline, lines) + newline;
        // an unclosed fence or comment earlier in the page would swallow the new block
        if (blocks(result).stream().noneMatch(b -> b.name().equals(spec.name()))) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "A block cannot be added at the end of this page");
        }
        return result;
    }

    /** Puts the given parts into the block's YAML, leaving its other settings. */
    private static void apply(Map<String, Object> yaml, BlockSpec spec) {
        if (spec.description() != null) {
            yaml.put("description", spec.description());
        }
        if (spec.datasource() != null) {
            yaml.put("source", spec.datasource());
        }
        if (spec.query() != null) {
            yaml.put("query", spec.query().replace("\r\n", "\n"));
        }
        if (spec.parameters() != null) {
            var parameters = new LinkedHashMap<String, Object>();
            spec.parameters().forEach((name, parameter) -> {
                if (!PARAMETER_NAME.matcher(name).matches() || parameter == null || !isValue(parameter.value())) {
                    throw failure(HttpStatus.BAD_REQUEST,
                            "Parameter " + name + " needs a value or a list of values");
                }
                var entry = new LinkedHashMap<String, Object>();
                entry.put("value", parameter.value());
                if (!isBlank(parameter.type())) {
                    entry.put("type", parameter.type());
                }
                parameters.put(name, entry);
            });
            if (parameters.isEmpty()) {
                yaml.remove("parameters");
            } else {
                yaml.put("parameters", parameters);
            }
        }
    }

    private static boolean isValue(Object value) {
        var items = value instanceof List<?> list ? list : java.util.Collections.singletonList(value);
        return !items.isEmpty() && items.stream()
                .allMatch(item -> item != null && !(item instanceof Map<?, ?>) && !(item instanceof List<?>));
    }

    /** Checks the block as it would be on the page, and runs it read only. */
    private void run(String path, String content, String blockName) {
        var block = find(content, blockName);
        var config = block.config();
        if (config == null) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "The block cannot be read: " + block.error());
        }
        if (isBlank(config.getSource()) || isBlank(config.getQuery())) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "The block needs both a source and a query");
        }
        try {
            SelectQuery.check(config.getQuery());
        } catch (IllegalArgumentException e) {
            throw failure(HttpStatus.BAD_REQUEST, blockName + ": " + e.getMessage());
        }
        var datasource = config.getSource().substring(config.getSource().lastIndexOf('/') + 1);
        var settings = configService.getDataSourceConfig(datasource);
        if (settings == null) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY, "Datasource not configured: " + datasource);
        }
        // the page runs its queries when it is viewed, with the datasource's own setting
        if (!settings.readOnly()) {
            throw failure(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Queries can only be added for read-only datasources, and " + datasource + " is not one");
        }

        var names = QueryParameters.names(config.getQuery());
        var declared = config.getParameters() == null ? List.<String>of() : List.copyOf(config.getParameters().keySet());
        var unused = declared.stream().filter(name -> !names.contains(name)).toList();
        if (!unused.isEmpty()) {
            throw failure(HttpStatus.BAD_REQUEST, "The query does not use: " + String.join(", ", unused));
        }
        var values = QueryParameters.values(config, block.sharedParams());
        var missing = names.stream().filter(name -> values.get(name) == null).toList();
        if (!missing.isEmpty()) {
            throw failure(HttpStatus.BAD_REQUEST, "Give a default value for: " + String.join(", ", missing));
        }
        for (var name : names) {
            try {
                QueryParameters.coerce(values.get(name), QueryParameters.declaredType(config, name));
            } catch (IllegalArgumentException e) {
                throw failure(HttpStatus.BAD_REQUEST, "Parameter " + name + ": " + e.getMessage());
            }
        }

        var translator = new DataBlockTranslator(configService::getDataSourceConfig, configService,
                new ParameterRegistry(), exchangeRateService);
        if (translator.lockedDatasource(config).isPresent()) {
            throw failure(HttpStatus.LOCKED, "Datasource " + datasource
                    + " has an encrypted password. Enter the encryption key in the app first.");
        }
        try {
            var file = new MarkdownFile(Path.of(configService.getDocsDirectory()), path);
            translator.fetch(config, file, block.sharedParams(), true, true);
        } catch (Exception e) {
            log.warn("Query of {} for {} failed", blockName, path, e);
            throw failure(HttpStatus.BAD_GATEWAY, "Query failed, so nothing was saved: " + e.getMessage());
        }
    }

    private static List<DataBlock> blocks(String content) {
        Node document = Parser.builder()
                .extensions(List.of(YamlFrontMatterExtension.create()))
                .includeSourceSpans(IncludeSourceSpans.BLOCKS)
                .build()
                .parse(content);
        return DataBlocks.read(document, Map.of());
    }

    private static DataBlock find(String content, String name) {
        return blocks(content).stream()
                .filter(b -> b.name().equals(name))
                .findFirst()
                .orElseThrow(() -> failure(HttpStatus.NOT_FOUND, "No data block named " + name));
    }

    private static ObjectMapper mapper() {
        return new ObjectMapper(new YAMLFactory()
                .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
                .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
                .enable(YAMLGenerator.Feature.ALWAYS_QUOTE_NUMBERS_AS_STRINGS));
    }

    private static List<String> fence(Map<String, Object> yaml) {
        String text;
        try {
            text = mapper().writeValueAsString(yaml).stripTrailing();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        // longer than any run of backticks in the values, which would otherwise end the block
        var fence = "```";
        var matcher = BACKTICKS.matcher(text);
        while (matcher.find()) {
            if (matcher.group(1).length() >= fence.length()) {
                fence = matcher.group(1) + "`";
            }
        }
        var lines = new ArrayList<String>();
        lines.add(fence + "data");
        lines.addAll(List.of(text.split("\r?\n", -1)));
        lines.add(fence);
        return lines;
    }

    /** One line of text with nothing markdown or the app would act on. */
    private static String plain(String what, String text) {
        var line = text.strip();
        if (line.chars().anyMatch(c -> Character.isISOControl(c) || "[]<>`".indexOf(c) >= 0)) {
            throw failure(HttpStatus.BAD_REQUEST, "The " + what + " must be one line without [ ] < > or `");
        }
        return line;
    }

    private Path existing(String path) {
        return DocsPaths.resolveEntry(Path.of(configService.getDocsDirectory()), path);
    }

    private Path newPage(String path) {
        if (isBlank(path) || !path.toLowerCase(Locale.ROOT).endsWith(".md")) {
            throw failure(HttpStatus.BAD_REQUEST, "path is required and ends in .md");
        }
        var parts = path.split("[/\\\\]");
        if (parts[0].equalsIgnoreCase("config") || java.util.Arrays.stream(parts)
                .anyMatch(part -> part.isEmpty() || part.startsWith(".") || !part.equals(part.strip())
                        || part.chars().anyMatch(c -> Character.isISOControl(c) || "<>:\"|?*".indexOf(c) >= 0))) {
            throw failure(HttpStatus.BAD_REQUEST, "Not a usable page path: " + path);
        }
        var file = existing(path);
        if (Files.exists(file)) {
            throw failure(HttpStatus.CONFLICT, path + " already exists");
        }
        return file;
    }

    private void write(String path, Path file, String content) {
        if (editLockService.isLocked(path)) {
            throw failure(HttpStatus.CONFLICT, path + " is open in the editor. Try again when it is closed.");
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static ResponseStatusException failure(HttpStatus status, String reason) {
        return new ResponseStatusException(status, reason);
    }
}
