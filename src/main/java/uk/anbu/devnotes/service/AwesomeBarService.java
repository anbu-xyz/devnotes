package uk.anbu.devnotes.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.anbu.devnotes.types.AwesomeCommand;
import uk.anbu.devnotes.types.AwesomeCommand.Action;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The awesome bar's commands, kept in {@code <docs>/config/awesome-bar.yaml}. */
@Service
@RequiredArgsConstructor
@Slf4j
public class AwesomeBarService {

    public static final List<AwesomeCommand> DEFAULTS = List.of(
            new AwesomeCommand(List.of("search", "s"), Action.SEARCH, ""),
            new AwesomeCommand(List.of("locate", "l"), Action.LOCATE, ""),
            new AwesomeCommand(List.of("todo", "t"), Action.TODO, ""),
            new AwesomeCommand(List.of("open", "o"), Action.OPEN, ""),
            new AwesomeCommand(List.of("help"), Action.HELP, ""),
            new AwesomeCommand(List.of("b64"), Action.BASE64_ENCODE, ""),
            new AwesomeCommand(List.of("b64d"), Action.BASE64_DECODE, ""),
            new AwesomeCommand(List.of("jwt"), Action.JWT, ""),
            new AwesomeCommand(List.of("g"), Action.WEB, "https://www.google.com/search?q=%s"));

    private static final Set<Action> LATER = Set.of(Action.BASE64_ENCODE, Action.BASE64_DECODE, Action.JWT);

    private final ConfigService configService;

    /** @param problem why the saved file could not be used, in which case the defaults are given */
    public record Commands(List<AwesomeCommand> commands, Optional<String> problem) {
    }

    private record Settings(List<AwesomeCommand> commands) {
    }

    private final ObjectMapper mapper = new ObjectMapper(new YAMLFactory());

    public Commands load() {
        var file = file();
        if (!Files.exists(file)) {
            return new Commands(DEFAULTS, Optional.empty());
        }
        try {
            var commands = mapper.readValue(file.toFile(), Settings.class).commands();
            validate(commands);
            return new Commands(withLaterCommands(commands), Optional.empty());
        } catch (IOException | RuntimeException e) {
            log.warn("Using the default awesome bar commands, as {} cannot be read", file, e);
            return new Commands(DEFAULTS, Optional.of("Could not read " + file + ": " + e.getMessage()));
        }
    }

    /** Settings saved before these commands existed get them, where their keywords are free. */
    private static List<AwesomeCommand> withLaterCommands(List<AwesomeCommand> saved) {
        var all = new ArrayList<>(saved);
        DEFAULTS.stream()
                .filter(command -> LATER.contains(command.action()))
                .filter(command -> saved.stream().noneMatch(other -> other.action() == command.action()
                        || other.keywords().stream().anyMatch(command.keywords().getFirst()::equalsIgnoreCase)))
                .forEach(all::add);
        return all;
    }

    /** @throws IllegalArgumentException with a message for the user when a command is not usable */
    public void save(List<AwesomeCommand> commands) throws IOException {
        validate(commands);
        var file = file();
        Files.createDirectories(file.getParent());
        mapper.writeValue(file.toFile(), Map.of("commands", commands));
    }

    public void reset() throws IOException {
        Files.deleteIfExists(file());
    }

    private Path file() {
        return Path.of(configService.getDocsDirectory(), "config", "awesome-bar.yaml");
    }

    private static void validate(List<AwesomeCommand> commands) {
        if (commands == null) {
            throw new IllegalArgumentException("No commands found");
        }
        var taken = new HashSet<String>();
        for (var command : commands) {
            if (command.action() == null || command.keywords() == null || command.keywords().isEmpty()) {
                throw new IllegalArgumentException("Every command needs a keyword and an action");
            }
            for (var keyword : command.keywords()) {
                if (keyword.isBlank() || keyword.startsWith("?") || keyword.chars().anyMatch(Character::isWhitespace)) {
                    throw new IllegalArgumentException(
                            "A keyword is one word that does not start with ?: '" + keyword + "'");
                }
                if (!taken.add(keyword.toLowerCase(Locale.ROOT))) {
                    throw new IllegalArgumentException("Keyword '" + keyword + "' is used twice");
                }
            }
            if (command.action() == Action.WEB && !isWebAddress(command.url())) {
                throw new IllegalArgumentException("The address for '" + command.keywords().getFirst()
                        + "' must start with https://, http:// or /, contain %s and have no spaces");
            }
        }
    }

    // other schemes, such as javascript:, must not end up in a redirect
    private static boolean isWebAddress(String url) {
        return url != null && url.matches("(?i)(https?://|/(?![/\\\\]))\\S*") && url.contains("%s");
    }
}
