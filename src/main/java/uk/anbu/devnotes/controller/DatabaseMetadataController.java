package uk.anbu.devnotes.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import gg.jte.TemplateEngine;
import gg.jte.TemplateOutput;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaDiff;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaReader;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.DatasourceConnections;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static j2html.TagCreator.button;
import static j2html.TagCreator.div;
import static j2html.TagCreator.each;
import static j2html.TagCreator.form;
import static j2html.TagCreator.input;
import static j2html.TagCreator.span;

@RestController
@RequiredArgsConstructor
@Slf4j
public class DatabaseMetadataController {

    private final ConfigService configService;
    private final TemplateEngine templateEngine;

    /** A datasource a block can be checked against. */
    public record Target(String name, String schema) {
    }

    /** What a block naming {@code datasource} can be checked against. */
    public record Choice(String datasource, String type, List<Target> targets) {
    }

    @GetMapping(value = "/database-metadata/targets", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<Choice> targets(@RequestParam("datasource") List<String> datasources) {
        return datasources.stream().distinct().map(this::choice).toList();
    }

    /** The datasources of the same type; one without a type, or unknown, can only be checked against itself. */
    private Choice choice(String datasource) {
        var config = configService.getDataSourceConfig(datasource);
        if (config == null || config.type() == null) {
            var schema = config == null ? null : config.schema();
            return new Choice(datasource, null, List.of(new Target(datasource, schema)));
        }
        var targets = configService.getDataSources().values().stream()
                .filter(other -> config.type().equalsIgnoreCase(other.type()))
                .map(other -> new Target(other.name(), other.schema()))
                .sorted(Comparator.comparing(Target::name))
                .toList();
        return new Choice(datasource, config.type(), targets);
    }

    /**
     * Compares a block with the live table. Without a {@code target}, and when there is more than one datasource
     * of the block's type, answers with the list to pick from.
     */
    @PostMapping(value = "/database-metadata/check", produces = MediaType.TEXT_HTML_VALUE)
    public String check(@RequestParam String datasource, @RequestParam String yamlContent,
                        @RequestParam(required = false) String target) {
        // Parse YAML
        DatabaseMetadataConfig config;
        try {
            ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
            config = yamlMapper.readValue(yamlContent, DatabaseMetadataConfig.class);
        } catch (Exception e) {
            log.warn("Failed to parse database-metadata YAML for check", e);
            return errorDiv("Invalid database-metadata YAML: " + e.getMessage());
        }

        if (config.getTable() == null || config.getTable().getName() == null) {
            return errorDiv("YAML must contain a 'table.name' field.");
        }
        String tableName = config.getTable().getName();

        // Resolve datasource
        if (configService.getDataSourceConfig(datasource) == null) {
            return errorDiv("Unknown datasource: '" + datasource + "'");
        }
        var choice = choice(datasource);
        if (target == null && choice.targets().size() > 1) {
            return picker(choice, yamlContent);
        }
        var chosen = target == null ? datasource : target;
        if (choice.targets().stream().noneMatch(t -> t.name().equals(chosen))) {
            return errorDiv("'" + chosen + "' is not a datasource of the same type as '" + datasource + "'");
        }
        var dsConfig = configService.getDataSourceConfig(chosen);
        var schema = dsConfig.schema() != null ? dsConfig.schema() : config.getTable().getSchema();
        var where = "datasource '" + chosen + "'" + (schema == null ? "" : ", schema '" + schema + "'");

        // Open JDBC connection
        try {
            var live = DatasourceConnections.run(dsConfig, true,
                    conn -> SchemaReader.table(conn, chosen, schema, tableName));
            if (live.isEmpty()) {
                return warnDiv("Table '" + tableName + "' not found in " + where + ".");
            }
            return renderDiffTemplate(tableName, where, config, live.get());
        } catch (Exception e) {
            log.error("JDBC error during database-metadata check for table '{}' on datasource '{}'",
                    tableName, chosen, e);
            return errorDiv("Connection error for datasource '" + chosen + "': " + e.getMessage());
        }
    }

    private static String picker(Choice choice, String yamlContent) {
        return div().withClass("db-meta-picker").with(
                form().attr("hx-post", "/database-metadata/check")
                        .attr("hx-target", "next .db-meta-diff-output")
                        .attr("hx-swap", "innerHTML")
                        .with(input().withType("hidden").withName("datasource").withValue(choice.datasource()))
                        .with(input().withType("hidden").withName("yamlContent").withValue(yamlContent))
                        .with(span().withText("Compare with a '" + choice.type() + "' datasource: "))
                        .with(each(choice.targets(), t -> button().withType("submit")
                                .withName("target").withValue(t.name())
                                .withClass("db-meta-target-btn")
                                .withText(t.schema() == null ? t.name() : t.name() + " (" + t.schema() + ")"))),
                div().withClass("db-meta-diff-output")).render();
    }

    private String renderDiffTemplate(String tableName, String where,
                                      DatabaseMetadataConfig config,
                                      DatabaseMetadataConfig live) {
        // `columns:` with nothing under it reads as null
        if (config.getColumns() == null) {
            config.setColumns(new LinkedHashMap<>());
        }
        var diff = SchemaDiff.compare(config, live);
        var differing = diff.changes().stream().map(SchemaDiff.Change::column).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int matched = (int) live.getColumns().keySet().stream()
                .filter(c -> !diff.addedColumns().contains(c.toLowerCase(Locale.ROOT))
                        && !differing.contains(c.toLowerCase(Locale.ROOT)))
                .count();

        // Build sorted Map<colName, type> for undocumented entries, and a YAML snippet ready to paste
        Map<String, String> undocumentedMap = new TreeMap<>();
        var yamlSb = new StringBuilder();
        for (String col : new TreeSet<>(diff.addedColumns())) {
            var column = live.getColumns().get(col);
            var typeField = column.getH2Type() != null ? "h2-type"
                    : column.getOracleType() != null ? "oracle-type" : "db-type";
            var type = column.getH2Type() != null ? column.getH2Type()
                    : column.getOracleType() != null ? column.getOracleType() : column.getDbType();
            undocumentedMap.put(col, type);
            yamlSb.append("  ").append(col).append(":\n");
            yamlSb.append("    ").append(typeField).append(": ").append(type).append("\n");
            yamlSb.append("    java-type: ").append(column.getJavaType()).append("\n");
        }
        var undocumentedYaml = yamlSb.isEmpty() ? "" : yamlSb.toString().stripTrailing();

        Map<String, Object> params = new HashMap<>();
        params.put("tableName", tableName);
        params.put("where", where);
        params.put("status", diff.isEmpty() ? "match" : "differ");
        params.put("matched", matched);
        params.put("changes", diff.changes());
        params.put("undocumented", undocumentedMap);
        params.put("ghosts", new TreeSet<>(diff.removedColumns()));
        params.put("undocumentedYaml", undocumentedYaml);

        TemplateOutput output = new StringOutput();
        templateEngine.render("database-metadata-diff.jte", params, output);
        return output.toString();
    }

    private static String errorDiv(String message) {
        return div().withClass("database-metadata-error").attr("data-status", "error")
                .withText("❌ " + message).render();
    }

    private static String warnDiv(String message) {
        return div().withClass("db-meta-diff-undocumented").attr("data-status", "missing")
                .withText("⚠️ " + message).render();
    }

}
