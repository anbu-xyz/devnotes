package uk.anbu.devnotes.module;

import uk.anbu.devnotes.types.AwesomeCommand;
import uk.anbu.devnotes.types.AwesomeCommand.Action;

import java.util.List;
import java.util.Optional;

/** Works out what a line typed into the awesome bar asks for. */
public final class AwesomeBar {

    /**
     * @param command the command named by the first word; empty when the line is simply searched for
     * @param argument the text after the keyword, or the text to search for
     */
    public record Request(Action action, Optional<AwesomeCommand> command, String argument) {
    }

    private AwesomeBar() {
    }

    /** Empty for a line with nothing to do. A leading {@code ?} searches for the rest, whatever it says. */
    public static Optional<Request> read(String line, List<AwesomeCommand> commands) {
        var text = line.strip();
        if (text.startsWith("?")) {
            return searchFor(text.substring(1).strip());
        }
        var words = text.split("\\s+", 2);
        var named = commands.stream()
                .filter(command -> command.keywords().stream().anyMatch(words[0]::equalsIgnoreCase))
                .findFirst();
        if (named.isEmpty()) {
            return searchFor(text);
        }
        var argument = words.length > 1 ? words[1].strip() : "";
        return Optional.of(new Request(named.get().action(), named, argument));
    }

    private static Optional<Request> searchFor(String text) {
        return text.isEmpty()
                ? Optional.empty()
                : Optional.of(new Request(Action.SEARCH, Optional.empty(), text));
    }
}
