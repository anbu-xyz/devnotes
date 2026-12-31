package uk.anbu.devnotes.controller;

import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** The Base64 page, which converts in the browser. */
@RestController
@RequiredArgsConstructor
public class Base64Controller {
    private final TemplateEngine templateEngine;

    @GetMapping("/base64")
    public ResponseEntity<String> base64() {
        var output = new StringOutput();
        templateEngine.render("tools/base64.jte", Map.of(), output);
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(output.toString());
    }
}
