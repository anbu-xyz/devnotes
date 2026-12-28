package uk.anbu.devnotes.controller;

import uk.anbu.devnotes.util.DocsPaths;
import gg.jte.TemplateEngine;
import gg.jte.TemplateOutput;
import gg.jte.output.StringOutput;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaBlocks;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaReader;
import uk.anbu.devnotes.service.SchemaPageService;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.DatasourceConnections;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;

@RestController
@RequiredArgsConstructor
@Slf4j
public class JdbcDatabaseController {

    private final ConfigService configService;
    private final TemplateEngine templateEngine;

    @GetMapping("/database")
    public ResponseEntity<String> databasePage() {
        Map<String, Object> model = Map.of(
                "dataSources", configService.getDataSources().keySet()
        );
        TemplateOutput output = new StringOutput();
        templateEngine.render("tools/database-metadata.jte", model, output);
        return ResponseEntity.ok(output.toString());
    }

    @PostMapping("/database/fetch-metadata")
    public ResponseEntity<String> fetchDatabaseMetadata(
            @RequestParam String configName,
            @RequestParam String targetName,
            @RequestParam(required = false) String schema,
            @RequestParam(required = false) String tablePattern) {

        ConfigService.DataSourceConfig config = configService.getDataSourceConfig(configName);
        if (config == null) {
            return ResponseEntity.badRequest().body("Invalid datasource configuration name");
        }

        try {
            var tables = fetchMetadata(config, configName, schema, tablePattern);
            String filePath = saveAllTablesAsMarkdownFile(tables, targetName);

            return ResponseEntity.status(HttpStatus.FOUND)
                    .header(org.springframework.http.HttpHeaders.LOCATION, "/markdown?filename=" + filePath)
                    .build();
        } catch (SQLException | IOException e) {
            log.error("Error fetching or saving database metadata", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Error: " + e.getMessage());
        }
    }

    private List<DatabaseMetadataConfig> fetchMetadata(
            ConfigService.DataSourceConfig dbConfig,
            String configName,
            String schema,
            String tablePattern) throws SQLException {

        return DatasourceConnections.run(dbConfig, false,
                conn -> SchemaReader.read(conn, configName, schema, tablePattern));
    }

    private String saveAllTablesAsMarkdownFile(List<DatabaseMetadataConfig> tables,
                                               String targetName) throws IOException {
        File targetFile = DocsPaths.resolveEntry(java.nio.file.Path.of(configService.getDocsDirectory()),
                "database", targetName + ".md").toFile();
        File parentDir  = targetFile.getParentFile();
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            log.error("Failed to create directory {}", parentDir.getAbsolutePath());
            throw new IOException("Failed to create directory: " + parentDir.getAbsolutePath());
        }
        // a schema page holds descriptions people wrote; it is updated through its sync, not replaced
        if (targetFile.isFile() && SchemaPageService.isSchemaPage(Files.readString(targetFile.toPath()))) {
            throw new IOException("database/" + targetName + ".md is a schema page. Choose another name.");
        }

        var content = tables.stream()
                .map(table -> String.join("\n", SchemaBlocks.write(table)))
                .collect(Collectors.joining("\n\n", "", "\n"));
        Files.writeString(targetFile.toPath(), content,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

        return "database/" + targetName + ".md";
    }
}
