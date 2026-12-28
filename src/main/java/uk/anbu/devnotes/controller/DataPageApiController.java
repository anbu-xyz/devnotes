package uk.anbu.devnotes.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import uk.anbu.devnotes.service.DataPageAuthoringService;
import uk.anbu.devnotes.service.DataPageService;

import java.util.List;
import java.util.Map;

/** The data blocks of opted-in pages, for agents; described at {@code /v3/api-docs}. */
@RestController
@RequestMapping(value = "/api/v1/data-pages", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@Tag(name = "Data pages", description = "Pages with SQL queries that the user has opted in with agent: true")
public class DataPageApiController {

    private final DataPageService dataPageService;
    private final DataPageAuthoringService authoringService;

    @Schema(name = "DataBlockDefinition")
    public record NewBlock(
            @Schema(description = "Plain one-line heading put above the block") String heading,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "open-trades") String name,
            String description,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "A read-only datasource") String datasource,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED,
                    example = "SELECT desk, amount FROM trades WHERE status = :status",
                    description = "One SELECT, with :name for each parameter") String query,
            @Schema(description = "Default value, and optionally type, by parameter name",
                    example = "{\"status\": {\"value\": \"OPEN\", \"type\": \"string\"}}")
            Map<String, DataPageAuthoringService.ParameterValue> parameters) {

        DataPageAuthoringService.BlockSpec spec() {
            return new DataPageAuthoringService.BlockSpec(heading, name, description, datasource, query, parameters);
        }
    }

    @Schema(name = "NewDataPage")
    public record NewPage(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "trades/open.md",
                    description = "Where in the docs folder; must not exist") String path,
            String title, String description, List<String> tags, List<NewBlock> blocks) {
    }

    @Schema(name = "AddDataBlock")
    public record AddBlock(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path,
                           @Schema(requiredMode = Schema.RequiredMode.REQUIRED) NewBlock block) {
    }

    @Schema(name = "DataBlockChanges", description = "Only the fields present are changed")
    public record BlockChanges(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String block,
            String description, String datasource, String query,
            @Schema(description = "Replaces all the block's parameters")
            Map<String, DataPageAuthoringService.ParameterValue> parameters) {
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "createDataPage", summary = "Create a data page",
            description = "Each query is run first; nothing is saved unless all succeed. The page is opted in.")
    public DataPageService.Page create(@RequestBody NewPage request) {
        return authoringService.create(request.path(), request.title(), request.description(), request.tags(),
                request.blocks() == null ? null : request.blocks().stream()
                        .map(b -> b == null ? null : b.spec()).toList());
    }

    @PostMapping(value = "/blocks", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(operationId = "addDataBlock", summary = "Add a query to a data page",
            description = "Appends a data block and returns its rows. Read the page first: an existing block "
                    + "may already answer the question, and parameter blocks above override defaults.")
    public DataPageService.Results addBlock(@RequestBody AddBlock request) {
        return authoringService.add(request.path(), request.block() == null ? null : request.block().spec());
    }

    @PatchMapping(value = "/blocks", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "changeDataBlock", summary = "Change a query in a data page",
            description = "Ask the user before changing a query they wrote. The block's other settings stay.")
    public DataPageService.Results changeBlock(@RequestBody BlockChanges request) {
        return authoringService.change(request.path(), request.block(), new DataPageAuthoringService.BlockSpec(
                null, null, request.description(), request.datasource(), request.query(), request.parameters()));
    }

    @Schema(name = "ResultsRequest")
    public record ResultsRequest(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "trades/open.md") String path,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "open-trades",
                    description = "Block name, from the page") String block,
            @Schema(description = "Values by parameter name; a list for IN (...). Those left out keep the "
                    + "page's defaults.", example = "{\"status\": \"OPEN\"}") Map<String, Object> parameters,
            @Schema(description = "Run the query again instead of using cached rows", defaultValue = "false")
            Boolean refresh) {
    }

    @GetMapping
    @Operation(operationId = "listDataPages", summary = "List the data pages")
    public List<DataPageService.PageSummary> list(
            @Parameter(description = "Only pages with this tag") @RequestParam(required = false) String tag,
            @Parameter(description = "Only pages whose path, tags or text contain this")
            @RequestParam(required = false) String q) {
        return dataPageService.pages(tag, q);
    }

    @GetMapping("/page")
    @Operation(operationId = "getDataPage", summary = "Read a data page and describe its queries",
            description = "The page's markdown, and each data block's query and parameters.")
    @ApiResponse(responseCode = "200", description = "The page")
    @ApiResponse(responseCode = "404", description = "No opted-in page at that path",
            content = @Content(schema = @Schema(implementation = TodoApiController.Error.class)))
    public DataPageService.Page page(@RequestParam String path) {
        return dataPageService.page(path);
    }

    @PostMapping(value = "/results", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "getDataResults", summary = "Get the rows of a data block",
            description = "Returns cached rows when there are any for these values; check fetchedAt and set "
                    + "refresh for current data. truncated means the row limit cut the result off.")
    @ApiResponse(responseCode = "200", description = "The rows")
    @ApiResponse(responseCode = "400", description = "Unknown, missing or invalid parameter",
            content = @Content(schema = @Schema(implementation = TodoApiController.Error.class)))
    @ApiResponse(responseCode = "404", description = "No such page or block",
            content = @Content(schema = @Schema(implementation = TodoApiController.Error.class)))
    @ApiResponse(responseCode = "422", description = "The block is not usable as written",
            content = @Content(schema = @Schema(implementation = TodoApiController.Error.class)))
    @ApiResponse(responseCode = "423", description = "The encryption key has not been entered in the app",
            content = @Content(schema = @Schema(implementation = TodoApiController.Error.class)))
    @ApiResponse(responseCode = "502", description = "The database refused the query or could not be reached",
            content = @Content(schema = @Schema(implementation = TodoApiController.Error.class)))
    public DataPageService.Results results(@RequestBody ResultsRequest request) {
        return dataPageService.results(request.path(), request.block(), request.parameters(),
                Boolean.TRUE.equals(request.refresh()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<TodoApiController.Error> failed(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(new TodoApiController.Error(e.getReason()));
    }
}
