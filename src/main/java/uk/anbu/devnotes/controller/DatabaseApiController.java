package uk.anbu.devnotes.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig;
import uk.anbu.devnotes.service.SchemaPageService;

import java.util.List;

/** Database metadata and the schema pages, for agents; described at {@code /v3/api-docs}. */
@RestController
@RequestMapping(value = "/api/v1/database", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@Tag(name = "Database schemas", description = "One page per logical schema, shared by its environments. "
        + "Only metadata is read from databases, never rows.")
public class DatabaseApiController {

    private final SchemaPageService schemaPageService;

    @Schema(name = "NewSchemaPage")
    public record NewPage(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "instrument",
                    description = "Your name for the schema; the page is database/<name>.md") String name,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "instruments-uat") String datasource,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "inst-uat-01",
                    description = "Exact schema name in that datasource") String schema) {
    }

    @Schema(name = "SchemaSource")
    public record SourceRequest(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String datasource,
            @Schema(description = "Exact schema name; for a sync, only needed when the page has several for "
                    + "the datasource") String schema) {
    }

    @GetMapping("/datasources")
    @Operation(operationId = "listDatasources", summary = "List the configured datasources")
    public List<String> datasources() {
        return schemaPageService.datasources();
    }

    @GetMapping("/datasources/{datasource}/schemas")
    @Operation(operationId = "listSchemas", summary = "List the schemas of a datasource")
    public List<String> schemas(@PathVariable String datasource) {
        return schemaPageService.schemas(datasource);
    }

    @GetMapping("/schema-pages")
    @Operation(operationId = "listSchemaPages", summary = "List the schema pages, their sources and tables")
    public List<SchemaPageService.PageSummary> pages() {
        return schemaPageService.pages();
    }

    @PostMapping(value = "/schema-pages", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "createSchemaPage", summary = "Create a schema page from a live schema",
            description = "Ask the user for the name, datasource and schema; do not guess them.")
    public SchemaPageService.Page create(@RequestBody NewPage request) {
        return schemaPageService.create(request.name(), request.datasource(), request.schema());
    }

    @GetMapping("/schema-pages/{name}")
    @Operation(operationId = "getSchemaPage", summary = "Read a schema's tables, columns, keys and indexes")
    public SchemaPageService.Page page(@PathVariable String name, @RequestParam(required = false) String table) {
        return schemaPageService.page(name, table);
    }

    @PostMapping(value = "/schema-pages/{name}/sources", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "addSchemaSource", summary = "Record another environment of the schema")
    public SchemaPageService.Page addSource(@PathVariable String name, @RequestBody SourceRequest request) {
        return schemaPageService.addSource(name, request.datasource(), request.schema());
    }

    @GetMapping("/schema-pages/{name}/diff")
    @Operation(operationId = "diffSchemaPage", summary = "Compare the page with one environment",
            description = "'added' is in the database only, 'removed' on the page only.")
    public SchemaPageService.Diff diff(@PathVariable String name, @RequestParam String datasource,
                                       @RequestParam(required = false) String schema) {
        return schemaPageService.diff(name, datasource, schema);
    }

    @PostMapping(value = "/schema-pages/{name}/sync", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "syncSchemaPage", summary = "Update the page from one environment",
            description = "Keeps descriptions, values and other text. Tables and columns that are not in that "
                    + "environment are removed, so check the diff first.")
    public SchemaPageService.SyncResult sync(@PathVariable String name, @RequestBody SourceRequest request) {
        return schemaPageService.sync(name, request.datasource(), request.schema());
    }

    @PatchMapping(value = "/schema-pages/{name}/tables/{table}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "describeSchemaTable", summary = "Set descriptions and value meanings",
            description = "What is left out stays; an empty string or object clears.")
    public DatabaseMetadataConfig annotate(@PathVariable String name, @PathVariable String table,
                                           @RequestBody SchemaPageService.TableNotes notes) {
        return schemaPageService.annotate(name, table, notes);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<TodoApiController.Error> failed(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(new TodoApiController.Error(e.getReason()));
    }
}
