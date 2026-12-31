package uk.anbu.devnotes.controller;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.mdtransform.tag.WikiPageIndex;
import uk.anbu.devnotes.module.AwesomeBar;
import uk.anbu.devnotes.service.AwesomeBarService;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.types.AwesomeCommand;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Runs a line typed into the awesome bar, from the toolbar box or a browser's address bar.
 * As any web address can reach it, {@code LocalOriginFilter} refuses other websites, and the only
 * thing it can change is adding a todo item.
 */
@RestController
@RequiredArgsConstructor
@Slf4j
public class GoController {

    private final AwesomeBarService awesomeBarService;
    private final ConfigService configService;
    private final TodoController todoController;

    @GetMapping("/go")
    public ResponseEntity<String> go(@RequestParam(name = "q", defaultValue = "") String line,
                                     HttpServletRequest request) {
        var read = AwesomeBar.read(line, awesomeBarService.load().commands());
        if (read.isEmpty()) {
            return redirect("/");
        }
        var argument = read.get().argument();
        return switch (read.get().action()) {
            case SEARCH -> redirect(argument.isEmpty() ? "/awesome-bar" : "/search?q=" + encode(argument));
            case LOCATE -> redirect(argument.isEmpty() ? "/awesome-bar" : "/searchLocation?q=" + encode(argument));
            case HELP -> redirect("/awesome-bar");
            case BASE64_ENCODE -> base64("text", argument);
            case BASE64_DECODE -> base64("encoded", argument);
            // no argument is passed on, as a token must not get into an address
            case JWT -> redirect("/tools/jwt");
            case OPEN -> open(argument);
            case TODO -> todo(argument, request);
            case WEB -> web(read.get().command().orElseThrow(), argument);
        };
    }

    /** Where the command used to be typed. */
    @GetMapping("/awesome-bar/command")
    public ResponseEntity<String> oldCommand(@RequestParam("q") String line) {
        return redirect("/go?q=" + encode(line));
    }

    private static ResponseEntity<String> base64(String box, String argument) {
        return redirect(argument.isEmpty() ? "/base64" : "/base64?" + box + "=" + encode(argument));
    }

    private ResponseEntity<String> open(String name) {
        if (name.isEmpty()) {
            return redirect("/");
        }
        return new WikiPageIndex(Path.of(configService.getDocsDirectory()), "index.md").resolve(name)
                .map(target -> redirect("/markdown?filename=" + encode(target.page())))
                .orElseGet(() -> redirect("/search?q=" + encode(name)));
    }

    private ResponseEntity<String> todo(String text, HttpServletRequest request) {
        var todoPage = "/markdown?filename=Todo.md";
        if (text.isEmpty()) {
            return redirect(todoPage);
        }
        if (!isAskedFor(request)) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore()).build();
        }
        var added = todoController.addFleetingItem(text);
        return added.getStatusCode().is2xxSuccessful() ? redirect(todoPage) : added;
    }

    // not a browser loading ahead of the user, nor a page fetching this as an image or a frame
    private static boolean isAskedFor(HttpServletRequest request) {
        for (var header : new String[]{"Sec-Purpose", "Purpose", "X-Moz"}) {
            var value = request.getHeader(header);
            if (value != null && value.toLowerCase(Locale.ROOT).contains("pre")) {
                return false;
            }
        }
        var destination = request.getHeader("Sec-Fetch-Dest");
        return "GET".equals(request.getMethod()) && (destination == null || "document".equals(destination));
    }

    private ResponseEntity<String> web(AwesomeCommand command, String argument) {
        if (argument.isEmpty() && command.url().startsWith("http")) {
            // the keyword alone goes to the site's front page
            var address = URI.create(command.url().replace("%s", ""));
            return redirect(address.getScheme() + "://" + address.getRawAuthority() + "/");
        }
        return redirect(command.url().replace("%s", encode(argument)));
    }

    // %20 rather than +, as %s may be part of a path
    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static ResponseEntity<String> redirect(String location) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, location)
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
