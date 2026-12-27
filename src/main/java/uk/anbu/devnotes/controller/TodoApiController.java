package uk.anbu.devnotes.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import uk.anbu.devnotes.service.TodoService;

import java.net.URI;
import java.util.List;
import java.util.Map;

/** The todo items of {@code Todo.md}, for agents and scripts; described at {@code /v3/api-docs}. */
@RestController
@RequestMapping(value = "/api/v1/todos", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@Tag(name = "Todos", description = "The user's todo items, kept in Todo.md")
public class TodoApiController {

    private final TodoService todoService;

    @Schema(name = "NewTodo")
    public record NewTodo(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "Renew the TLS certificate") String summary,
            @Schema(allowableValues = {"not-started", "in-progress", "completed"}, defaultValue = "not-started")
            String status,
            @Schema(format = "date", example = "2027-01-31") String due,
            @Schema(description = "Markdown", example = "See ticket **#1234**") String description) {
    }

    @Schema(name = "TodoChanges", description = "Only the fields present are changed")
    public record TodoChanges(
            @Schema(example = "Renew the TLS certificate") String summary,
            @Schema(allowableValues = {"not-started", "in-progress", "completed"}, nullable = true) String status,
            @Schema(format = "date", nullable = true) String due,
            @Schema(description = "Markdown", nullable = true) String description) {
    }

    @Schema(name = "Error")
    public record Error(String error) {
    }

    @GetMapping
    @Operation(operationId = "listTodos", summary = "List todo items",
            description = "Items in the order they are shown, newest additions first.")
    public List<TodoService.Todo> list(
            @Parameter(description = "Only items with this status. Items without a status count as not-started.",
                    schema = @Schema(allowableValues = {"not-started", "in-progress", "completed"}))
            @RequestParam(required = false) String status) {
        return todoService.list(status);
    }

    @GetMapping("/{id}")
    @Operation(operationId = "getTodo", summary = "Read one todo item")
    @ApiResponse(responseCode = "200", description = "The item")
    @ApiResponse(responseCode = "404", description = "No item with that id",
            content = @Content(schema = @Schema(implementation = Error.class)))
    public TodoService.Todo get(@PathVariable String id) {
        return todoService.get(id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "createTodo", summary = "Add a todo item",
            description = "The item is added at the top of the list, dated today.")
    @ApiResponse(responseCode = "201", description = "The new item")
    @ApiResponse(responseCode = "400", description = "Invalid field",
            content = @Content(schema = @Schema(implementation = Error.class)))
    @ApiResponse(responseCode = "409", description = "Todo.md is open in the editor",
            content = @Content(schema = @Schema(implementation = Error.class)))
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<TodoService.Todo> create(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(schema = @Schema(implementation = NewTodo.class)))
            @RequestBody Map<String, Object> fields) {
        var todo = todoService.create(fields);
        return ResponseEntity.created(URI.create("/api/v1/todos/" + todo.id())).body(todo);
    }

    @PatchMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "updateTodo", summary = "Change a todo item, including its status",
            description = "Send only the fields to change. null clears status, due or description.")
    @ApiResponse(responseCode = "200", description = "The changed item")
    @ApiResponse(responseCode = "400", description = "Invalid field",
            content = @Content(schema = @Schema(implementation = Error.class)))
    @ApiResponse(responseCode = "404", description = "No item with that id",
            content = @Content(schema = @Schema(implementation = Error.class)))
    @ApiResponse(responseCode = "409", description = "Todo.md is open in the editor",
            content = @Content(schema = @Schema(implementation = Error.class)))
    public TodoService.Todo update(
            @PathVariable String id,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(schema = @Schema(implementation = TodoChanges.class),
                            examples = @ExampleObject(name = "complete", value = "{\"status\": \"completed\"}")))
            @RequestBody Map<String, Object> fields) {
        return todoService.update(id, fields);
    }

    @DeleteMapping("/{id}")
    @Operation(operationId = "deleteTodo", summary = "Delete a todo item",
            description = "Permanent. To mark an item done, set its status to completed instead.")
    @ApiResponse(responseCode = "204", description = "Deleted")
    @ApiResponse(responseCode = "404", description = "No item with that id",
            content = @Content(schema = @Schema(implementation = Error.class)))
    @ApiResponse(responseCode = "409", description = "Todo.md is open in the editor",
            content = @Content(schema = @Schema(implementation = Error.class)))
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String id) {
        todoService.delete(id);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Error> failed(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(new Error(e.getReason()));
    }
}
