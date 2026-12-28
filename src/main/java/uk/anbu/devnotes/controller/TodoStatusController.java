package uk.anbu.devnotes.controller;

import uk.anbu.devnotes.util.DocsPaths;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.HtmlBlock;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.mdtransform.block.TodoBlockTranslator;
import uk.anbu.devnotes.mdtransform.block.TodoConfig;
import uk.anbu.devnotes.service.TodoService;
import uk.anbu.devnotes.service.ConfigService;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;

import static uk.anbu.devnotes.util.FileBasedCache.generateHash;

@RestController
@RequestMapping("/todo")
@RequiredArgsConstructor
@Slf4j
public class TodoStatusController {

    private final ConfigService configService;

    private final TodoService todoService;

    /**
     * Advances the status of a single todo item and returns the re-rendered widget HTML.
     * Body: {@code { markdownFile, todoId, itemIndex }}.
     */
    @PostMapping(value = "/advance-status",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> advanceStatus(@RequestBody Map<String, Object> body) {
        var markdownFileOpt = Optional.ofNullable(body.get("markdownFile"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var todoIdOpt = Optional.ofNullable(body.get("todoId"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var itemIndexOpt = Optional.ofNullable(body.get("itemIndex"))
                .map(Object::toString);

        if (markdownFileOpt.isEmpty() || todoIdOpt.isEmpty() || itemIndexOpt.isEmpty()) {
            return ResponseEntity.badRequest().body("missing markdownFile, todoId, or itemIndex");
        }

        int itemIndex;
        try {
            itemIndex = Integer.parseInt(itemIndexOpt.get());
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().body("itemIndex must be an integer");
        }

        try {
            var mdPathOpt = resolveMdPath(markdownFileOpt.get());
            if (mdPathOpt.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("markdown file not found: " + markdownFileOpt.get());
            }

            var result = updateTodoStatus(mdPathOpt.get(), todoIdOpt.get(), itemIndex);
            if (result.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("todo block not found: " + todoIdOpt.get());
            }

            var html = new TodoBlockTranslator()
                    .translate(result.get().newYaml())
                    .map(HtmlBlock::getLiteral);

            return html.map(ResponseEntity::ok)
                    .orElse(ResponseEntity.internalServerError().body("failed to re-render todo block"));
        } catch (Exception e) {
            log.error("Error advancing todo item status", e);
            return ResponseEntity.internalServerError().body("error: " + e.getMessage());
        }
    }

    // ── helpers ───────────────────────────────────────────────────────────────

    private Optional<Path> resolveMdPath(String markdownFileStr) {
        var mdPath = DocsPaths.resolve(Paths.get(configService.getDocsDirectory()), markdownFileStr);
        if (Files.exists(mdPath) && Files.isRegularFile(mdPath)) {
            return Optional.of(mdPath);
        }
        return Optional.empty();
    }

    /** Advances the status of item {@code itemIndex} in the block identified by {@code todoId}. */
    private Optional<TodoService.BlockUpdate> updateTodoStatus(Path file, String todoId, int itemIndex)
            throws Exception {
        return todoService.updateBlock(file, todoId, config -> {
            var item = itemAt(config, itemIndex);
            item.setStatus(nextStatus(item.getStatus()));
        });
    }

    private TodoConfig.TodoItem itemAt(TodoConfig config, int itemIndex) {
        var items = config.getItems();
        if (itemIndex < 0 || itemIndex >= items.size()) {
            throw new IllegalArgumentException("itemIndex out of range: " + itemIndex);
        }
        return items.get(itemIndex);
    }

    private TodoConfig.TodoStatus nextStatus(TodoConfig.TodoStatus current) {
        if (current == null) return TodoConfig.TodoStatus.NOT_STARTED;
        return switch (current) {
            case NOT_STARTED -> TodoConfig.TodoStatus.IN_PROGRESS;
            case IN_PROGRESS -> TodoConfig.TodoStatus.COMPLETED;
            case COMPLETED   -> TodoConfig.TodoStatus.NOT_STARTED;
        };
    }

    // ── add-item ──────────────────────────────────────────────────────────────

    /**
     * Prepends a new item to the top of a todo block and returns the re-rendered widget HTML.
     * Body: {@code { markdownFile, todoId, summary, due?, description?, status? }}.
     * The {@code created} date is always set to today (UTC).
     */
    @PostMapping(value = "/add-item",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> addItem(@RequestBody Map<String, Object> body) {
        var markdownFileOpt = Optional.ofNullable(body.get("markdownFile"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var todoIdOpt = Optional.ofNullable(body.get("todoId"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var summaryOpt = Optional.ofNullable(body.get("summary"))
                .map(Object::toString).filter(s -> !s.isBlank());

        if (markdownFileOpt.isEmpty() || todoIdOpt.isEmpty() || summaryOpt.isEmpty()) {
            return ResponseEntity.badRequest().body("missing markdownFile, todoId, or summary");
        }

        var dueStr = Optional.ofNullable(body.get("due"))
                .map(Object::toString).filter(s -> !s.isBlank()).orElse(null);
        var description = Optional.ofNullable(body.get("description"))
                .map(Object::toString).filter(s -> !s.isBlank()).orElse(null);
        var statusStr = Optional.ofNullable(body.get("status"))
                .map(Object::toString).filter(s -> !s.isBlank()).orElse(null);

        try {
            var mdPathOpt = resolveMdPath(markdownFileOpt.get());
            if (mdPathOpt.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("markdown file not found: " + markdownFileOpt.get());
            }

            var result = prependTodoItem(mdPathOpt.get(), todoIdOpt.get(),
                    summaryOpt.get(), dueStr, description, statusStr);
            if (result.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("todo block not found: " + todoIdOpt.get());
            }

            var html = new TodoBlockTranslator()
                    .translate(result.get().newYaml())
                    .map(HtmlBlock::getLiteral);

            return html.map(ResponseEntity::ok)
                    .orElse(ResponseEntity.internalServerError().body("failed to re-render todo block"));
        } catch (Exception e) {
            log.error("Error adding todo item", e);
            return ResponseEntity.internalServerError().body("error: " + e.getMessage());
        }
    }

    private Optional<TodoService.BlockUpdate> prependTodoItem(Path file, String todoId,
                                                                String summary, String dueStr,
                                                                String description, String statusStr)
            throws Exception {
        return todoService.updateBlock(file, todoId,
                config -> prependItem(config, summary, dueStr, description, statusStr));
    }

    private void prependItem(TodoConfig config, String summary, String dueStr,
                             String description, String statusStr) {
        var newItem = new TodoConfig.TodoItem();
        newItem.setSummary(summary);
        newItem.setCreated(LocalDate.now());
        if (dueStr != null) {
            newItem.setDue(LocalDate.parse(dueStr));
        }
        if (description != null) {
            newItem.setDescription(description);
        }
        if (statusStr != null) {
            TodoConfig.TodoStatus status = switch (statusStr) {
                case "in-progress" -> TodoConfig.TodoStatus.IN_PROGRESS;
                case "completed"   -> TodoConfig.TodoStatus.COMPLETED;
                default            -> TodoConfig.TodoStatus.NOT_STARTED;
            };
            newItem.setStatus(status);
        }

        var items = new ArrayList<TodoConfig.TodoItem>();
        items.add(newItem);
        if (config.getItems() != null) {
            items.addAll(config.getItems());
        }
        config.setItems(items);
    }

    // ── edit-item ─────────────────────────────────────────────────────────────

    /**
     * Updates an existing todo item in place and returns the re-rendered widget HTML.
     * Body: {@code { markdownFile, todoId, itemIndex, summary, due?, description?, status? }}.
     * The {@code created} date of the item is preserved unchanged.
     */
    @PostMapping(value = "/edit-item",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> editItem(@RequestBody Map<String, Object> body) {
        var markdownFileOpt = Optional.ofNullable(body.get("markdownFile"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var todoIdOpt = Optional.ofNullable(body.get("todoId"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var summaryOpt = Optional.ofNullable(body.get("summary"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var itemIndexOpt = Optional.ofNullable(body.get("itemIndex"))
                .map(Object::toString);

        if (markdownFileOpt.isEmpty() || todoIdOpt.isEmpty() || summaryOpt.isEmpty() || itemIndexOpt.isEmpty()) {
            return ResponseEntity.badRequest().body("missing markdownFile, todoId, summary, or itemIndex");
        }

        int itemIndex;
        try {
            itemIndex = Integer.parseInt(itemIndexOpt.get());
        } catch (NumberFormatException e) {
            return ResponseEntity.badRequest().body("itemIndex must be an integer");
        }

        var dueStr = Optional.ofNullable(body.get("due"))
                .map(Object::toString).filter(s -> !s.isBlank()).orElse(null);
        var description = Optional.ofNullable(body.get("description"))
                .map(Object::toString).filter(s -> !s.isBlank()).orElse(null);
        var statusStr = Optional.ofNullable(body.get("status"))
                .map(Object::toString).filter(s -> !s.isBlank()).orElse(null);

        try {
            var mdPathOpt = resolveMdPath(markdownFileOpt.get());
            if (mdPathOpt.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("markdown file not found: " + markdownFileOpt.get());
            }

            var result = updateTodoItem(mdPathOpt.get(), todoIdOpt.get(), itemIndex,
                    summaryOpt.get(), dueStr, description, statusStr);
            if (result.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("todo block not found: " + todoIdOpt.get());
            }

            var html = new TodoBlockTranslator()
                    .translate(result.get().newYaml())
                    .map(HtmlBlock::getLiteral);

            return html.map(ResponseEntity::ok)
                    .orElse(ResponseEntity.internalServerError().body("failed to re-render todo block"));
        } catch (Exception e) {
            log.error("Error editing todo item", e);
            return ResponseEntity.internalServerError().body("error: " + e.getMessage());
        }
    }

    private Optional<TodoService.BlockUpdate> updateTodoItem(Path file, String todoId, int itemIndex,
                                                             String summary, String dueStr,
                                                             String description, String statusStr)
            throws Exception {
        return todoService.updateBlock(file, todoId,
                config -> editItem(itemAt(config, itemIndex), summary, dueStr, description, statusStr));
    }

    private void editItem(TodoConfig.TodoItem item, String summary, String dueStr,
                          String description, String statusStr) {
        item.setSummary(summary);
        item.setDue(dueStr != null ? LocalDate.parse(dueStr) : null);
        item.setDescription(description);
        if (statusStr != null) {
            TodoConfig.TodoStatus status = switch (statusStr) {
                case "in-progress" -> TodoConfig.TodoStatus.IN_PROGRESS;
                case "completed"   -> TodoConfig.TodoStatus.COMPLETED;
                default            -> TodoConfig.TodoStatus.NOT_STARTED;
            };
            item.setStatus(status);
        } else {
            item.setStatus(null);
        }
    }

    // ── save-filters ──────────────────────────────────────────────────────────

    /**
     * Persists the filter-checkbox state into the todo block's YAML and returns
     * the new {@code data-todo-id} hash (plain text) so the browser can update the
     * widget's data attribute without a full DOM swap.
     * <p>
     * Body: {@code { markdownFile, todoId, "not-started": bool, "in-progress": bool, "completed": bool }}.
     */
    @PostMapping(value = "/save-filters",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> saveFilters(@RequestBody Map<String, Object> body) {
        var markdownFileOpt = Optional.ofNullable(body.get("markdownFile"))
                .map(Object::toString).filter(s -> !s.isBlank());
        var todoIdOpt = Optional.ofNullable(body.get("todoId"))
                .map(Object::toString).filter(s -> !s.isBlank());

        if (markdownFileOpt.isEmpty() || todoIdOpt.isEmpty()) {
            return ResponseEntity.badRequest().body("missing markdownFile or todoId");
        }

        // null / missing values default to true (visible)
        boolean notStarted = !Boolean.FALSE.equals(body.get("not-started"));
        boolean inProgress = !Boolean.FALSE.equals(body.get("in-progress"));
        boolean completed  = !Boolean.FALSE.equals(body.get("completed"));

        try {
            var mdPathOpt = resolveMdPath(markdownFileOpt.get());
            if (mdPathOpt.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("markdown file not found: " + markdownFileOpt.get());
            }

            var result = updateFilters(mdPathOpt.get(), todoIdOpt.get(), notStarted, inProgress, completed);
            if (result.isEmpty()) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("todo block not found: " + todoIdOpt.get());
            }
            return ResponseEntity.ok(generateHash(result.get().newYaml().stripTrailing()));
        } catch (Exception e) {
            log.error("Error saving todo filters", e);
            return ResponseEntity.internalServerError().body("error: " + e.getMessage());
        }
    }

    private Optional<TodoService.BlockUpdate> updateFilters(Path file, String todoId,
                                                            boolean notStarted, boolean inProgress,
                                                            boolean completed) throws Exception {
        return todoService.updateBlock(file, todoId,
                config -> updateConfigFilters(config, notStarted, inProgress, completed));
    }

    /**
     * Sets the {@code filters} section according to the given visibility flags. When all are visible the
     * {@code filters} key is omitted entirely, keeping the YAML clean.
     */
    private void updateConfigFilters(TodoConfig config,
                                     boolean notStarted, boolean inProgress,
                                     boolean completed) {

        if (notStarted && inProgress && completed) {
            config.setFilters(null);
        } else {
            var f = new TodoConfig.FilterConfig();
            f.setNotStarted(!notStarted ? Boolean.FALSE : null);
            f.setInProgress(!inProgress ? Boolean.FALSE : null);
            f.setCompleted(!completed   ? Boolean.FALSE : null);
            config.setFilters(f);
        }
    }

}