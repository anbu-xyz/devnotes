package uk.anbu.devnotes.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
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
