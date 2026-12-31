package uk.anbu.devnotes.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import uk.anbu.devnotes.mdtransform.block.TodoConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static uk.anbu.devnotes.util.FileBasedCache.generateHash;

/**
 * Reads and writes the {@code ```todo} blocks of markdown files, for both the buttons on a page and
 * the todo API. Every change to a file is made while holding {@link #FILE_LOCK}, so that two requests
 * cannot overwrite each other.
 */
@Service
@RequiredArgsConstructor
public class TodoService {

    /** The file the todo API works on, in the docs folder. */
    public static final String FILE_NAME = "Todo.md";

    public static final Object FILE_LOCK = new Object();

    private static final Set<String> FIELDS = Set.of("summary", "status", "due", "description");

    /** A block anywhere in a file, as addressed by the page buttons. */
    private static final Pattern ANY_BLOCK =
            Pattern.compile("(```todo[^\\r\\n]*\\r?\\n)(.*?)(\\r?\\n[ \\t]*```)", Pattern.DOTALL);

    /** A block whose fences start their lines; unlike {@link #ANY_BLOCK} it may be empty. */
    private static final Pattern API_BLOCK =
            Pattern.compile("^(```todo[^\\r\\n]*\\r?\\n)(.*?)^(```)", Pattern.DOTALL | Pattern.MULTILINE);

    private final ConfigService configService;

    private final EditLockService editLockService;

    /** A todo item as the API shows it. */
    public record Todo(String id, String summary, String status, String created, String due, String description,
                       String completed) {
    }

    public record BlockUpdate(String updatedMarkdown, String newYaml) {
    }

    @FunctionalInterface
    public interface BlockChange {
        void apply(TodoConfig config) throws Exception;
    }

    // ── page buttons ──────────────────────────────────────────────────────────

    /**
     * Applies {@code change} to every block of {@code file} whose content hashes to {@code todoId}.
     *
     * @return the new content, or empty if there is no such block
     */
    public Optional<BlockUpdate> updateBlock(Path file, String todoId, BlockChange change) throws Exception {
        synchronized (FILE_LOCK) {
            var matcher = ANY_BLOCK.matcher(Files.readString(file));
            var updated = new StringBuilder();
            String newYaml = null;
            while (matcher.find()) {
                var replacement = matcher.group();
                if (generateHash(matcher.group(2).stripTrailing()).equals(todoId)) {
                    var config = parse(matcher.group(2));
                    change.apply(config);
                    newYaml = write(config);
                    // stripTrailing() avoids a blank line before the closing fence
                    replacement = matcher.group(1) + newYaml.stripTrailing() + matcher.group(3);
                }
                matcher.appendReplacement(updated, Matcher.quoteReplacement(replacement));
            }
            matcher.appendTail(updated);
            if (newYaml == null) {
                return Optional.empty();
            }
            Files.writeString(file, updated.toString());
            return Optional.of(new BlockUpdate(updated.toString(), newYaml));
        }
    }

    // ── API ───────────────────────────────────────────────────────────────────

    public List<Todo> list(String status) {
        var wanted = status == null ? null : parseStatus(status);
        synchronized (FILE_LOCK) {
            var items = load().config().getItems();
            var ids = ids(items);
            var result = new ArrayList<Todo>();
            for (int i = 0; i < items.size(); i++) {
                // an item without a status has not been started
                var actual = Objects.requireNonNullElse(items.get(i).getStatus(), TodoConfig.TodoStatus.NOT_STARTED);
                if (wanted == null || wanted == actual) {
                    result.add(view(items.get(i), ids.get(i)));
                }
            }
            return result;
        }
    }

    public Todo get(String id) {
        synchronized (FILE_LOCK) {
            var items = load().config().getItems();
            var ids = ids(items);
            int index = indexOf(ids, id);
            return view(items.get(index), id);
        }
    }

    /** Adds an item at the top of the list, creating the file or the block if necessary. */
    public Todo create(Map<String, Object> fields) {
        checkFields(fields);
        if (!fields.containsKey("summary")) {
            throw invalid("summary is required");
        }
        var item = new TodoConfig.TodoItem();
        item.setStatus(TodoConfig.TodoStatus.NOT_STARTED);
        apply(item, fields);
        if (item.getStatus() == null) {
            item.setStatus(TodoConfig.TodoStatus.NOT_STARTED);
        }
        item.setCreated(LocalDate.now());
        item.setId(UUID.randomUUID().toString().substring(0, 8));
        synchronized (FILE_LOCK) {
            checkNotBeingEdited();
            var document = load();
            document.config().getItems().add(0, item);
            save(document);
        }
        return view(item, item.getId());
    }

    /** Changes the fields present in {@code fields}; a null value clears an optional field. */
    public Todo update(String id, Map<String, Object> fields) {
        checkFields(fields);
        synchronized (FILE_LOCK) {
            checkNotBeingEdited();
            var document = load();
            var items = document.config().getItems();
            var ids = ids(items);
            var item = items.get(indexOf(ids, id));
            keepIds(items, ids, item);
            apply(item, fields);
            save(document);
            return view(item, id);
        }
    }

    public void delete(String id) {
        synchronized (FILE_LOCK) {
            checkNotBeingEdited();
            var document = load();
            var items = document.config().getItems();
            var ids = ids(items);
            int index = indexOf(ids, id);
            keepIds(items, ids, items.get(index));
            items.remove(index);
            save(document);
        }
    }

    // ── items ─────────────────────────────────────────────────────────────────

    /** The id of each item: the stored one, or else one derived from its summary and created date. */
    private static List<String> ids(List<TodoConfig.TodoItem> items) {
        var used = new HashSet<String>();
        items.stream().map(TodoConfig.TodoItem::getId).filter(Objects::nonNull).forEach(used::add);
        var ids = new ArrayList<String>();
        for (var item : items) {
            var id = item.getId();
            if (id == null) {
                var base = derivedId(item);
                id = base;
                for (int n = 2; !used.add(id); n++) {
                    id = base + "-" + n;
                }
            }
            ids.add(id);
        }
        return ids;
    }

    private static String derivedId(TodoConfig.TodoItem item) {
        return generateHash(item.getSummary() + "\n" + item.getCreated()).substring(0, 8);
    }

    /**
     * Stores the id of an item about to change, so that it keeps it. Items that look the same get theirs
     * stored too, as their numbered ids would otherwise move to one another.
     */
    private static void keepIds(List<TodoConfig.TodoItem> items, List<String> ids, TodoConfig.TodoItem changing) {
        var alike = derivedId(changing);
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            if (item == changing || derivedId(item).equals(alike)) {
                item.setId(ids.get(i));
            }
        }
    }

    private static int indexOf(List<String> ids, String id) {
        int index = ids.indexOf(id);
        if (index < 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No todo item with id " + id);
        }
        return index;
    }

    private static void checkFields(Map<String, Object> fields) {
        for (var field : fields.entrySet()) {
            if (!FIELDS.contains(field.getKey())) {
                throw invalid("Unknown field '" + field.getKey() + "'; use summary, status, due or description");
            }
            if (field.getValue() != null && !(field.getValue() instanceof String)) {
                throw invalid(field.getKey() + " must be a string");
            }
        }
        if (fields.containsKey("summary") && isBlank(fields.get("summary"))) {
            throw invalid("summary must not be empty");
        }
    }

    private static void apply(TodoConfig.TodoItem item, Map<String, Object> fields) {
        fields.forEach((name, raw) -> {
            var value = isBlank(raw) ? null : raw.toString();
            switch (name) {
                case "summary" -> item.setSummary(value.strip());
                case "status" -> item.setStatus(value == null ? null : parseStatus(value));
                case "due" -> item.setDue(value == null ? null : parseDate(value));
                default -> item.setDescription(value);
            }
        });
    }

    private static boolean isBlank(Object value) {
        return value == null || value.toString().isBlank();
    }

    private static TodoConfig.TodoStatus parseStatus(String status) {
        return switch (status) {
            case "not-started" -> TodoConfig.TodoStatus.NOT_STARTED;
            case "in-progress" -> TodoConfig.TodoStatus.IN_PROGRESS;
            case "completed" -> TodoConfig.TodoStatus.COMPLETED;
            default -> throw invalid("status must be not-started, in-progress or completed");
        };
    }

    private static LocalDate parseDate(String date) {
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw invalid("due must be a date like 2027-01-31");
        }
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }

    private static Todo view(TodoConfig.TodoItem item, String id) {
        var status = item.getStatus() == null ? null : item.getStatus().name().toLowerCase().replace('_', '-');
        return new Todo(id, item.getSummary(), status, Objects.toString(item.getCreated(), null),
                Objects.toString(item.getDue(), null), item.getDescription(),
                Objects.toString(item.getCompleted(), null));
    }

    // ── file ──────────────────────────────────────────────────────────────────

    /** The API's file, and where in it the first todo block's content is; {@code start} is -1 without one. */
    private record Document(Path file, String markdown, int start, int end, TodoConfig config) {
    }

    private Document load() {
        var file = Path.of(configService.getDocsDirectory()).resolve(FILE_NAME);
        try {
            var markdown = Files.exists(file) ? Files.readString(file) : "";
            var matcher = API_BLOCK.matcher(markdown);
            var found = matcher.find();
            var config = found ? parse(matcher.group(2)) : new TodoConfig();
            config.setItems(new ArrayList<>(Objects.requireNonNullElse(config.getItems(), List.of())));
            return found
                    ? new Document(file, markdown, matcher.start(2), matcher.end(2), config)
                    : new Document(file, markdown, -1, -1, config);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT,
                    "The todo block in " + FILE_NAME + " cannot be read", e);
        }
    }

    private void save(Document document) {
        var markdown = document.markdown();
        var eol = markdown.contains("\r\n") ? "\r\n" : "\n";
        try {
            var yaml = write(document.config()).stripTrailing().replace("\n", eol) + eol;
            String updated;
            if (document.start() >= 0) {
                updated = markdown.substring(0, document.start()) + yaml + markdown.substring(document.end());
            } else {
                var before = markdown.isBlank() ? "# Todo" + eol : markdown.stripTrailing() + eol;
                updated = before + eol + "```todo" + eol + yaml + "```" + eol;
            }
            Files.createDirectories(document.file().getParent());
            Files.writeString(document.file(), updated);
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save " + FILE_NAME, e);
        }
    }

    private void checkNotBeingEdited() {
        if (editLockService.isLocked(FILE_NAME)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    FILE_NAME + " is open in the editor; close it and try again");
        }
    }

    private static TodoConfig parse(String yaml) throws IOException {
        return yaml.isBlank() ? new TodoConfig() : mapper().readValue(yaml, TodoConfig.class);
    }

    private static String write(TodoConfig config) throws IOException {
        if (config.getItems() != null) {
            config.getItems().forEach(item -> item.dateCompletion(LocalDate.now()));
        }
        return mapper().writeValueAsString(config);
    }

    private static ObjectMapper mapper() {
        var factory = new YAMLFactory()
                .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
                .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES);
        return new ObjectMapper(factory)
                .registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    }
}
