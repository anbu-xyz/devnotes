package uk.anbu.devnotes.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import gg.jte.TemplateEngine;
import gg.jte.TemplateOutput;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaReader;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.DatasourceConnections;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static j2html.TagCreator.div;

@RestController
@RequiredArgsConstructor
@Slf4j
public class DatabaseMetadataController {

    private final ConfigService configService;
    private final TemplateEngine templateEngine;

    @PostMapping(value = "/database-metadata/check", produces = MediaType.TEXT_HTML_VALUE)
    public String check(@RequestParam String datasource, @RequestParam String yamlContent) {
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
        ConfigService.DataSourceConfig dsConfig = configService.getDataSourceConfig(datasource);
        if (dsConfig == null) {
            return errorDiv("Unknown datasource: '" + datasource + "'");
        }

        // Open JDBC connection
        var schema = config.getTable().getSchema();
        try {
            var live = DatasourceConnections.run(dsConfig, false,
                    conn -> SchemaReader.table(conn, datasource, schema, tableName));
            if (live.isEmpty()) {
                return warnDiv("Table '" + tableName + "' not found in datasource '" + datasource + "'.");
            }
            return renderDiffTemplate(tableName, config, live.get());
        } catch (Exception e) {
            log.error("JDBC error during database-metadata check for table '{}' on datasource '{}'",
                    tableName, datasource, e);
            return errorDiv("Connection error for datasource '" + datasource + "': " + e.getMessage());
        }
    }

    private String renderDiffTemplate(String tableName,
                                      DatabaseMetadataConfig config,
                                      DatabaseMetadataConfig live) {
        // Names are compared ignoring case
        Map<String, DatabaseMetadataConfig.ColumnConfig> liveByName = live.getColumns();

        Set<String> wikiNames = new TreeSet<>();
        if (config.getColumns() != null) {
            config.getColumns().keySet().forEach(k -> wikiNames.add(k.toLowerCase()));
        }
        Set<String> liveNames = new TreeSet<>(liveByName.keySet());

        Set<String> matched      = new TreeSet<>(liveNames); matched.retainAll(wikiNames);
        Set<String> undocumented = new TreeSet<>(liveNames); undocumented.removeAll(wikiNames);
        Set<String> ghosts       = new TreeSet<>(wikiNames); ghosts.removeAll(liveNames);

        // Build sorted Map<colName, type> for undocumented entries, and a YAML snippet ready to paste
        Map<String, String> undocumentedMap = new TreeMap<>();
        var yamlSb = new StringBuilder();
        for (String col : undocumented) {
            var column = liveByName.get(col);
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
        params.put("matched", matched);
        params.put("undocumented", undocumentedMap);
        params.put("ghosts", ghosts);
        params.put("undocumentedYaml", undocumentedYaml);

        TemplateOutput output = new StringOutput();
        templateEngine.render("database-metadata-diff.jte", params, output);
        return output.toString();
    }

    private static String errorDiv(String message) {
        return div().withClass("database-metadata-error").withText("❌ " + message).render();
    }

    private static String warnDiv(String message) {
        return div().withClass("db-meta-diff-undocumented").withText("⚠️ " + message).render();
    }

}
