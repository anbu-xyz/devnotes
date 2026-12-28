package uk.anbu.devnotes.controller;

import gg.jte.TemplateEngine;
import gg.jte.output.StringOutput;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.service.AwesomeBarService;
import uk.anbu.devnotes.types.AwesomeCommand;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/** The awesome bar's settings page, and the description that lets a browser add it as a search engine. */
@RestController
@RequiredArgsConstructor
@Slf4j
public class AwesomeBarController {

    private final AwesomeBarService awesomeBarService;
    private final TemplateEngine templateEngine;

    @GetMapping("/awesome-bar")
    public ResponseEntity<String> settings(@RequestParam(name = "saved", defaultValue = "false") boolean saved,
                                           HttpServletRequest request) {
        var loaded = awesomeBarService.load();
        return page(loaded.commands(), loaded.problem().orElse(null), saved, request);
    }

    /** One {@code keywords}, {@code action} and {@code url} value per row; a row without keywords is dropped. */
    @PostMapping("/awesome-bar")
    public ResponseEntity<String> save(@RequestParam MultiValueMap<String, String> form, HttpServletRequest request)
            throws IOException {
        var commands = commands(form);
        try {
            awesomeBarService.save(commands);
        } catch (IllegalArgumentException e) {
            return page(commands, e.getMessage(), false, request);
        }
        return redirect("/awesome-bar?saved=true");
    }

    @PostMapping("/awesome-bar/reset")
    public ResponseEntity<String> reset() throws IOException {
        awesomeBarService.reset();
        return redirect("/awesome-bar?saved=true");
    }

    @GetMapping("/opensearch.xml")
    public ResponseEntity<String> openSearch(HttpServletRequest request) {
        var description = """
                <?xml version="1.0" encoding="UTF-8"?>
                <OpenSearchDescription xmlns="http://a9.com/-/spec/opensearch/1.1/">
                  <ShortName>devnotes</ShortName>
                  <Description>Search and commands for devnotes</Description>
                  <InputEncoding>UTF-8</InputEncoding>
                  <Url type="text/html" method="get" template="%s/go?q={searchTerms}"/>
                </OpenSearchDescription>
                """.formatted(address(request));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/opensearchdescription+xml"))
                .body(description);
    }

    private static List<AwesomeCommand> commands(MultiValueMap<String, String> form) {
        var keywords = form.getOrDefault("keywords", List.of());
        var actions = form.getOrDefault("action", List.of());
        var urls = form.getOrDefault("url", List.of());
        var commands = new ArrayList<AwesomeCommand>();
        for (var row = 0; row < keywords.size(); row++) {
            var words = Arrays.stream(keywords.get(row).split("[,\\s]+")).filter(word -> !word.isEmpty()).toList();
            if (words.isEmpty()) {
                continue;
            }
            var action = AwesomeCommand.Action.of(actions.get(row));
            var url = action == AwesomeCommand.Action.WEB && row < urls.size() ? urls.get(row).strip() : "";
            commands.add(new AwesomeCommand(words, action, url));
        }
        return commands;
    }

    private ResponseEntity<String> page(List<AwesomeCommand> commands, String error, boolean saved,
                                        HttpServletRequest request) {
        var model = new HashMap<String, Object>();
        model.put("commands", commands);
        model.put("errorMessage", error);
        model.put("saved", saved);
        model.put("searchAddress", address(request) + "/go?q=%s");
        var output = new StringOutput();
        templateEngine.render("tools/awesome-bar.jte", model, output);
        return ResponseEntity.status(HttpStatus.OK).contentType(MediaType.TEXT_HTML).body(output.toString());
    }

    // the name the browser used, which LocalOriginFilter has already checked
    private static String address(HttpServletRequest request) {
        return request.getScheme() + "://" + request.getHeader("Host");
    }

    private static ResponseEntity<String> redirect(String location) {
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, location).build();
    }
}
