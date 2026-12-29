package uk.anbu.devnotes.controller;

import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.service.LinkAuditService;

import java.io.IOException;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@Slf4j
public class LinkAuditController {

    private final LinkAuditService linkAuditService;
    private final TemplateEngine templateEngine;

    @GetMapping("/tools/link-audit")
    public ResponseEntity<String> page() {
        try {
            var output = new StringOutput();
            templateEngine.render("tools/link-audit.jte", Map.of("report", linkAuditService.audit()), output);
            return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(output.toString());
        } catch (Exception e) {
            log.error("Error performing link audit", e);
            return ResponseEntity.internalServerError().body("Error performing link audit: " + e.getMessage());
        }
    }

    @PostMapping("/tools/link-audit/preview")
    public ResponseEntity<Object> preview(@RequestParam String page, @RequestParam int start,
                                          @RequestParam String version, @RequestParam LinkAuditService.Action action,
                                          @RequestParam(required = false) String target) {
        return answer(() -> linkAuditService.preview(page, start, version, action, target));
    }

    @PostMapping("/tools/link-audit/apply")
    public ResponseEntity<Object> apply(@RequestParam String page, @RequestParam int start,
                                        @RequestParam String version, @RequestParam LinkAuditService.Action action,
                                        @RequestParam(required = false) String target) {
        return answer(() -> linkAuditService.apply(page, start, version, action, target));
    }

    private interface Work {
        LinkAuditService.Change change() throws IOException;
    }

    private static ResponseEntity<Object> answer(Work work) {
        try {
            return ResponseEntity.ok(work.change());
        } catch (IllegalArgumentException e) {
            return refused(HttpStatus.BAD_REQUEST, e);
        } catch (IllegalStateException e) {
            return refused(HttpStatus.CONFLICT, e);
        } catch (IOException e) {
            log.error("Error changing a link", e);
            return refused(HttpStatus.INTERNAL_SERVER_ERROR, e);
        }
    }

    private static ResponseEntity<Object> refused(HttpStatus status, Exception e) {
        return ResponseEntity.status(status).contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
    }
}
