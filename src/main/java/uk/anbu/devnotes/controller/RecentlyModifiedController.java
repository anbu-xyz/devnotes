package uk.anbu.devnotes.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import gg.jte.TemplateEngine;
import gg.jte.TemplateOutput;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.service.RecentFiles;
import uk.anbu.devnotes.service.RecentViews;
import uk.anbu.devnotes.types.RecentlyModifiedList;
import uk.anbu.devnotes.types.RecentlyModifiedListEntry;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;

@Slf4j
@RequiredArgsConstructor
@RestController
public class RecentlyModifiedController {

    private final RecentFiles recentFiles;
    private final RecentViews recentViews;
    private final TemplateEngine templateEngine;
    private final ObjectMapper objectMapper;

    /** What the JSON form returns: the changed pages in `results`, and the ones viewed. */
    public record RecentPages(List<String> extensions, List<RecentlyModifiedListEntry> results,
                              List<RecentlyModifiedListEntry> viewed) {
    }

    @GetMapping("/recent")
    public ResponseEntity<String> locateRecentFiles(
            @RequestParam(value= "json", required = false, defaultValue = "false") boolean renderJsonResults) {
        try {
            // the page opens with the last scan's result and then asks for a fresh one; JSON is always fresh
            var last = renderJsonResults ? Optional.<RecentlyModifiedList>empty() : recentFiles.last();
            var changed = last.orElseGet(recentFiles::fresh);
            var viewed = recentViews.list();
            if (renderJsonResults) {
                var pages = new RecentPages(changed.extensions(), changed.results(), viewed);
                return ResponseEntity.ok()
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .body(objectMapper.writeValueAsString(pages));
            }
            TemplateOutput output = new StringOutput();
            var params = new HashMap<String, Object>();
            params.put("changed", changed.results());
            params.put("viewed", viewed);
            params.put("checking", last.isPresent());
            templateEngine.render("tools/recently-modified.jte", params, output);
            return ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.TEXT_HTML)
                    .body(output.toString());
        } catch (Exception e) {
            log.error("Error searching", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Error finding recent files");
        }
    }
}
