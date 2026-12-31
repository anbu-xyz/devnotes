package uk.anbu.devnotes.module;

import uk.anbu.devnotes.scripting.ScriptEnvironment;
import groovy.lang.Binding;
import groovy.xml.MarkupBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.Node;
import org.commonmark.node.Text;
import uk.anbu.devnotes.markdown.code.groovyblock.GroovyCodeblockConfig;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import static uk.anbu.devnotes.util.FileBasedCache.readFromFile;
import static uk.anbu.devnotes.util.FileBasedCache.saveOutput;

@Slf4j
public class GroovyRenderer {

    private final Supplier<Optional<String>> chromeDriverLocationSupplier;

    private final ScriptEnvironment scripts;

    public GroovyRenderer(Supplier<Optional<String>> chromeDriverLocationSupplier, ScriptEnvironment scripts) {
        this.chromeDriverLocationSupplier = chromeDriverLocationSupplier;
        this.scripts = scripts;
    }

    /** The result of a script or expression as text. */
    public String evaluate(String script) {
        return scripts.evaluate(script);
    }

    /**
     * The output of a block's script: its return value, or for {@code markup} what it built with the
     * {@code html} variable.
     */
    private String run(String script, String targetType) {
        if (!"markup".equals(targetType)) {
            return scripts.evaluate(script);
        }
        var built = new StringWriter();
        var binding = new Binding();
        binding.setVariable("html", new MarkupBuilder(built));
        scripts.shell(binding).evaluate(script);
        return built.toString();
    }

    private GroovyOutput processGroovyCodeBlock(GroovyCodeBlockRequest request) throws Exception {
        setEnvVariables();
        var outputString = run(request.groovyScript, request.targetType);
        var node = convertOutputToNode(request.targetType, outputString);
        return new GroovyOutput(outputString, node);
    }

    public Optional<Node> renderResult(FencedCodeBlock codeBlock, String cacheFileName) {
        return renderResultFromParsed(parseYamlConfig(codeBlock.getLiteral()), cacheFileName);
    }

    /**
     * Renders the groovy block and wraps the output in a {@code <div class="groovy-block">}
     * container that carries a {@code data-groovy-id} attribute for client-side refresh.
     * When the config has {@code controls-enabled: false} the wrapper also gets
     * {@code data-groovy-controls="false"}, which tells the JS not to inject the ⋮ menu.
     */
    public Optional<Node> renderResultWrapped(FencedCodeBlock codeBlock, String cacheFileName,
                                              String groovyId) {
        var parsed = parseYamlConfig(codeBlock.getLiteral());
        return renderResultFromParsed(parsed, cacheFileName)
                .map(node -> wrapInGroovyBlock(node, groovyId, parsed.config().controlsEnabled()));
    }

    /** What a block's script printed when it last ran. */
    public record SavedOutput(String type, String output) {
    }

    /**
     * The saved output of a {@code groovy-exec} block. Nothing is run. Empty when the script has not run
     * yet; a block that does not cache has none.
     */
    public static Optional<SavedOutput> savedOutput(String literal, String cacheFileName) {
        var parsed = parseYamlConfig(literal);
        var file = Paths.get(cacheFileName);
        if (!parsed.config().cachingEnabled() || !Files.exists(file)) {
            return Optional.empty();
        }
        return Optional.of(new SavedOutput(parsed.targetType(), readFromFile(file, cacheFileName)));
    }

    public static boolean savesOutput(String literal) {
        return parseYamlConfig(literal).config().cachingEnabled();
    }

    /**
     * Executes a Groovy script with the given target type and returns the rendered HTML string.
     * Any execution error is embedded in a {@code <pre>} block rather than thrown.
     */
    public String executeToHtml(String groovyScript, String targetType) {
        try {
            setEnvVariables();
            var outputString = run(groovyScript, targetType);
            var node = convertOutputToNode(targetType, outputString);
            return convertNodeToHtml(node);
        } catch (Exception e) {
            log.error("Error executing Groovy script in playground", e);
            return "<pre class=\"groovy-text-output\">" + escapeHtml(e.getMessage()) + "</pre>";
        }
    }

    /** A script's output shown as the given output type shows it. */
    public static String outputToHtml(String targetType, String output) {
        return convertNodeToHtml(convertOutputToNode(targetType, output));
    }

    /**
     * Forces re-execution by deleting any existing cache file, then delegates to
     * {@link #renderResultWrapped}.
     */
    public Optional<Node> renderResultFresh(FencedCodeBlock codeBlock, String cacheFileName,
                                            String groovyId) {
        Path outputFile = Paths.get(cacheFileName);
        try {
            Files.deleteIfExists(outputFile);
        } catch (IOException e) {
            log.warn("Could not delete Groovy cache file {}", cacheFileName, e);
        }
        return renderResultWrapped(codeBlock, cacheFileName, groovyId);
    }

    // -------------------------------------------------------------------------
    // Config parsing
    // -------------------------------------------------------------------------

    /**
     * Parses the block configuration from the YAML header at the top of the block body.
     *
     * <p>The body must contain a {@code ---} separator on its own line; everything before it
     * is parsed as YAML config and everything after is the Groovy script.  If no separator is
     * found the entire body is treated as the script with default config.
     */
    static ParsedConfig parseYamlConfig(String literal) {
        var separator = "\n---\n";
        int sepIdx = literal.indexOf(separator);
        String yamlPart;
        String scriptPart;
        if (sepIdx >= 0) {
            yamlPart = literal.substring(0, sepIdx).trim();
            scriptPart = literal.substring(sepIdx + separator.length());
        } else {
            // No separator - treat the entire body as script with defaults
            return new ParsedConfig("html", literal, new GroovyCodeBlockConfig(true, true));
        }

        if (yamlPart.isBlank()) {
            return new ParsedConfig("html", scriptPart, new GroovyCodeBlockConfig(true, true));
        }

        try {
            var mapper = new ObjectMapper(new YAMLFactory());
            var yamlCfg = mapper.readValue(yamlPart, GroovyCodeblockConfig.class);
            var output = yamlCfg.getOutput() != null ? yamlCfg.getOutput() : "html";
            var config = new GroovyCodeBlockConfig(yamlCfg.isCacheEnabled(), yamlCfg.isControlsEnabled());
            return new ParsedConfig(output, scriptPart, config);
        } catch (Exception e) {
            log.warn("Failed to parse YAML header in groovy block: {}", e.getMessage());
            return new ParsedConfig("html", scriptPart, new GroovyCodeBlockConfig(true, true));
        }
    }


    // -------------------------------------------------------------------------
    // Core rendering
    // -------------------------------------------------------------------------

    private Optional<Node> renderResultFromParsed(ParsedConfig parsed, String cacheFileName) {
        var request = new GroovyCodeBlockRequest(parsed.script(), parsed.targetType(), parsed.config());
        var outputFile = Paths.get(cacheFileName);

        Node node;
        if (request.config().cachingEnabled()) {
            if (Files.exists(outputFile)) {
                var outputString = readFromFile(outputFile, cacheFileName);
                node = convertOutputToNode(parsed.targetType(), outputString);
            } else {
                try {
                    var output = processGroovyCodeBlock(request);
                    saveOutput(outputFile, output.outputString());
                    node = output.node();
                } catch (Exception e) {
                    log.error("Error rendering Groovy result with caching enabled", e);
                    node = new Text("Error executing Groovy script: " + e.getMessage());
                }
            }
        } else {
            try {
                var output = processGroovyCodeBlock(request);
                node = output.node();
            } catch (Exception e) {
                log.error("Error rendering Groovy result with caching disabled", e);
                node = new Text("Error executing Groovy script: " + e.getMessage());
            }
        }
        return Optional.of(node);
    }

    private static HtmlBlock wrapInGroovyBlock(Node node, String groovyId, boolean showControls) {
        var innerHtml = convertNodeToHtml(node);
        var wrapper = new HtmlBlock();
        var controlsAttr = showControls ? "" : " data-groovy-controls=\"false\"";
        var blockIdDisplay = "<div class=\"block-id-display\">Block ID: " + groovyId + "</div>";
        wrapper.setLiteral("<div class=\"groovy-block\" data-groovy-id=\"" + groovyId + "\"" + controlsAttr + ">"
                + innerHtml + blockIdDisplay + "</div>\n");
        return wrapper;
    }

    private static String convertNodeToHtml(Node node) {
        if (node instanceof HtmlBlock htmlBlock) {
            return htmlBlock.getLiteral();
        } else if (node instanceof Text text) {
            return "<pre class=\"groovy-text-output\">" + escapeHtml(text.getLiteral()) + "</pre>";
        } else if (node instanceof FencedCodeBlock fcb) {
            var lang = fcb.getInfo() != null ? fcb.getInfo() : "text";
            return "<pre><code class=\"language-" + lang + "\">"
                    + escapeHtml(fcb.getLiteral()) + "</code></pre>";
        }
        return "<pre>" + escapeHtml(node.toString()) + "</pre>";
    }

    private static String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Node convertOutputToNode(String targetType, String output) {
        switch (targetType) {
            case "html", "markup" -> {
                HtmlBlock htmlBlock = new HtmlBlock();
                htmlBlock.setLiteral(output);
                return htmlBlock;
            }
            case "text" -> {
                return new Text(output);
            }
            case "code-block" -> {
                FencedCodeBlock fencedCodeBlock = new FencedCodeBlock();
                fencedCodeBlock.setInfo("text");
                fencedCodeBlock.setLiteral(output);
                return fencedCodeBlock;
            }
            case "csv-table", "csv-table-with-header" -> {
                return csvToHtmlTable(targetType, output);
            }
            case null, default -> {
                return new Text(String.format("Error: Unknown target type '%s', use target type 'html', 'markup', 'text', " +
                        "'code-block', 'csv-table' or 'csv-table-with-header'", targetType));
            }
        }
    }

    private void setEnvVariables() {
        if (chromeDriverLocationSupplier.get().isPresent()) {
            log.info("Setting chrome driver location to {}", chromeDriverLocationSupplier.get().get());
            System.setProperty("webdriver.chrome.driver", Objects.requireNonNull(chromeDriverLocationSupplier.get().orElse(null)));
        } else {
            log.info("Chrome driver location not set");
        }
    }

    private static Node csvToHtmlTable(String targetType, String output) {
        String[] lines = output.split("\n");
        StringBuilder tableHtml = new StringBuilder();
        tableHtml.append("<table>");
        if ("csv-table-with-header".equals(targetType)) {
            String[] header = lines[0].split(",");
            tableHtml.append("<tr>");
            for (String headerCell : header) {
                tableHtml.append("<th>").append(headerCell).append("</th>");
            }
            tableHtml.append("</tr>");
            lines = Arrays.copyOfRange(lines, 1, lines.length);
        }
        for (String line : lines) {
            String[] cells = line.split(",");
            tableHtml.append("<tr>");
            for (String cell : cells) {
                tableHtml.append("<td>").append(cell).append("</td>");
            }
            tableHtml.append("</tr>");
        }
        tableHtml.append("</table>");

        HtmlBlock htmlBlock = new HtmlBlock();
        htmlBlock.setLiteral(tableHtml.toString());
        return htmlBlock;
    }

    // -------------------------------------------------------------------------
    // Internal types
    // -------------------------------------------------------------------------

    /** Holds the fully-parsed configuration extracted from either format. */
    record ParsedConfig(String targetType, String script, GroovyCodeBlockConfig config) {}

    private record GroovyCodeBlockConfig(Boolean cachingEnabled, Boolean controlsEnabled) {}

    private record GroovyCodeBlockRequest(String groovyScript, String targetType, GroovyCodeBlockConfig config) {}

    private record GroovyOutput(String outputString, Node node) {}
}
