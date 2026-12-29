package uk.anbu.devnotes.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import gg.jte.TemplateEngine;
import gg.jte.TemplateOutput;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.service.RecentFiles;
import uk.anbu.devnotes.types.RecentlyModifiedList;
import uk.anbu.devnotes.types.SearchResultList;

import java.util.HashMap;
import java.util.Optional;

@Slf4j
@RequiredArgsConstructor
@RestController
public class RecentlyModifiedController {

    private final RecentFiles recentFiles;
    private final TemplateEngine templateEngine;
    private final ObjectMapper objectMapper;

    @GetMapping("/recent")
    public ResponseEntity<String> locateRecentFiles(
            @RequestParam(value= "json", required = false, defaultValue = "false") boolean renderJsonResults) {
        try {
            // the page opens with the last scan's result and then asks for a fresh one; JSON is always fresh
            var last = renderJsonResults ? Optional.<RecentlyModifiedList>empty() : recentFiles.last();
            if (last.isPresent()) {
                return page(last.get(), templateEngine, true);
            }
            var result = recentFiles.fresh();

            if (result.results().isEmpty()) {
                return ResponseEntity.notFound().build();
            } else {
                if (renderJsonResults) {
                    return renderJsonResults(result);
                } else {
                    return renderHtmlResults(result);
                }
            }
        } catch (Exception e) {
            log.error("Error searching", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Error finding last modified files");
        }
    }

    private ResponseEntity<String> renderJsonResults(RecentlyModifiedList result) throws JsonProcessingException {
        var jsonOutput = objectMapper.writeValueAsString(result);
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(jsonOutput);
    }

    private ResponseEntity<String> renderHtmlResults(RecentlyModifiedList result) {
        return constructResponse(result, templateEngine);
    }

    static ResponseEntity<String> constructResponse(RecentlyModifiedList result,
                                                    TemplateEngine templateEngine) {
        if (result.results().size() == 1) {
            return ResponseEntity
                    .status(HttpStatus.FOUND)
                    .header(HttpHeaders.LOCATION, "/markdown?filename=" + result.results().get(0).fileName())
                    .build();
        } else {
            return page(result, templateEngine, false);
        }
    }

    /** @param checking whether the result is an old one that the page is to replace */
    private static ResponseEntity<String> page(RecentlyModifiedList result, TemplateEngine templateEngine,
                                               boolean checking) {
        TemplateOutput output = new StringOutput();
        var params = new HashMap<String, Object>();
        params.put("extensions", result.extensions());
        params.put("results", result);
        params.put("checking", checking);
        templateEngine.render("tools/recently-modified.jte", params, output);
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.TEXT_HTML)
                .body(output.toString());
    }
}
