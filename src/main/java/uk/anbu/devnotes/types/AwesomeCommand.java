package uk.anbu.devnotes.types;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.List;
import java.util.Locale;

/**
 * @param keywords words that run the command; the first is its name, the rest are aliases
 * @param url      address containing {@code %s}; used by {@link Action#WEB} only
 */
public record AwesomeCommand(List<String> keywords, Action action, String url) {

    public enum Action {
        SEARCH("Search inside files"),
        LOCATE("Find files by name"),
        TODO("Add a todo"),
        OPEN("Open a page"),
        HELP("Show the commands"),
        BASE64_ENCODE("Encode as Base64"),
        BASE64_DECODE("Decode Base64"),
        JWT("Open the JWT parser"),
        WEB("Web address");

        private final String label;

        Action(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        @JsonValue
        public String id() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }

        @JsonCreator
        public static Action of(String id) {
            return valueOf(id.toUpperCase(Locale.ROOT).replace('-', '_'));
        }
    }
}
