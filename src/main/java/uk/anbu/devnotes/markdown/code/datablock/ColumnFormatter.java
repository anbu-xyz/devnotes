package uk.anbu.devnotes.markdown.code.datablock;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The {@code template}, {@code link} and {@code format} keys of {@code column-formats}. */
public final class ColumnFormatter {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)}");

    // decimals are kept as written, not rounded through a double
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .nodeFactory(JsonNodeFactory.withExactBigDecimals(true))
            .build();

    private ColumnFormatter() {
    }

    /**
     * The template with each {@code {name}} replaced by the value looked up for it. A name the lookup
     * does not know stays as written.
     */
    public static String template(String template, Function<String, Optional<String>> lookup) {
        return PLACEHOLDER.matcher(template).replaceAll(match ->
                Matcher.quoteReplacement(lookup.apply(match.group(1)).orElse(match.group())));
    }

    /**
     * The address made from a link template, when it is safe to link to. Values are URL-encoded,
     * unless the template is a single placeholder and so the value is the whole address.
     */
    public static Optional<String> link(String template, Function<String, Optional<String>> lookup) {
        var whole = PLACEHOLDER.matcher(template.strip()).matches();
        var address = template(template, whole ? lookup : name -> lookup.apply(name).map(ColumnFormatter::encode))
                .strip();
        return Optional.of(address).filter(ColumnFormatter::isSafe);
    }

    /** The text as indented JSON, when it is a JSON object or array. */
    public static Optional<String> prettyJson(String text) {
        try {
            var tree = JSON.readTree(text);
            return tree.isContainerNode()
                    ? Optional.of(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(tree)
                            .replace("\r\n", "\n"))
                    : Optional.empty();
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static boolean isSafe(String address) {
        var lower = address.toLowerCase(Locale.ROOT);
        if (lower.startsWith("/")) {
            // "//host" and "/\host" leave this site
            return !lower.startsWith("//") && !lower.startsWith("/\\");
        }
        return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:");
    }
}
