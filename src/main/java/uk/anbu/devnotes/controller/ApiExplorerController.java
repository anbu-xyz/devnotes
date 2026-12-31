package uk.anbu.devnotes.controller;

import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Swagger UI over the app's own API, described at {@code /v3/api-docs}. */
@RestController
@RequiredArgsConstructor
public class ApiExplorerController {

    /** The version of the {@code org.webjars:swagger-ui} dependency. */
    static final String SWAGGER_UI = "/webjars/swagger-ui/5.36.0";

    private final TemplateEngine templateEngine;

    @GetMapping("/tools/api")
    public ResponseEntity<String> explorer() {
        var output = new StringOutput();
        templateEngine.render("tools/api-explorer.jte", Map.of("swaggerUi", SWAGGER_UI), output);
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(output.toString());
    }
}
