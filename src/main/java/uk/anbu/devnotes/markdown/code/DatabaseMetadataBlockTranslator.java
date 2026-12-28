package uk.anbu.devnotes.markdown.code;

import uk.anbu.devnotes.mdtransform.Markdowns;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Node;
import uk.anbu.devnotes.mdtransform.BlockHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import j2html.tags.ContainerTag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.HtmlBlock;
import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig;
import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaDiff;

import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static j2html.TagCreator.*;

@Slf4j
@RequiredArgsConstructor
public class DatabaseMetadataBlockTranslator implements BlockHandler {

    @Override
    public String type() {
        return "database-metadata";
    }

    @Override
    public Optional<String> markdown(FencedCodeBlock block) {
        DatabaseMetadataConfig config;
        try {
            config = new ObjectMapper(new YAMLFactory()).readValue(block.getLiteral(), DatabaseMetadataConfig.class);
        } catch (Exception e) {
            return Optional.empty();
        }
        var table = config.getTable();
        var title = new StringBuilder("**").append(table == null || table.getName() == null
                ? "(unnamed)" : table.getName()).append("**");
        if (table != null && "view".equals(table.getType())) {
            title.append(" (view)");
        }
        if (table != null && table.getDatasource() != null) {
            title.append(", datasource ").append(table.getDatasource());
        }
        if (table != null && table.getDescription() != null) {
            title.append(": ").append(Markdowns.line(table.getDescription()));
        }

        var headers = List.of("Column", "DB type", "Oracle type", "H2 type", "Java type", "Description",
                "Values", "Constraints");
        var constraints = hasConstraints(config);
        var rows = new ArrayList<List<String>>();
        config.getColumns().forEach((name, column) -> rows.add(Arrays.asList(name, column.getDbType(),
                column.getOracleType(), column.getH2Type(), column.getJavaType(), column.getDescription(),
                column.getValues() == null ? "" : column.getValues().entrySet().stream()
                        .map(v -> v.getKey() + " = " + v.getValue()).collect(Collectors.joining("; ")),
                constraints ? constraintsOf(config, name) : "")));
        // columns with nothing in them are left out
        var used = IntStream.range(0, headers.size())
                .filter(i -> i == 0 || rows.stream().anyMatch(r -> r.get(i) != null && !r.get(i).isBlank()))
                .boxed().toList();
        var result = new StringBuilder(title).append("\n\n").append(Markdowns.table(
                used.stream().map(headers::get).toList(),
                rows.stream().map(r -> used.stream().map(r::get).toList()).toList()));
        if (!config.getIndexes().isEmpty()) {
            result.append("\n\nIndexes: ").append(config.getIndexes().stream()
                    .map(SchemaDiff::describe).collect(Collectors.joining(", ")));
        }
        if (config.getForeignKeys().stream().anyMatch(k -> k.getColumns().size() > 1)) {
            result.append("\n\nForeign keys: ").append(config.getForeignKeys().stream()
                    .map(SchemaDiff::describe).collect(Collectors.joining(", ")));
        }
        return Optional.of(result.toString());
    }

    @Override
    public Optional<Node> html(FencedCodeBlock block) {
        return translate(block.getLiteral()).map(Node.class::cast);
    }

    public Optional<HtmlBlock> translate(String yaml) {
        try {
            ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
            DatabaseMetadataConfig config = yamlMapper.readValue(yaml, DatabaseMetadataConfig.class);
            return Optional.of(buildHtmlBlock(config, yaml));
        } catch (Exception e) {
            log.error("Error parsing database-metadata block", e);
            HtmlBlock errorBlock = new HtmlBlock();
            errorBlock.setLiteral(
                div().withClass("database-metadata-error")
                    .withText("Error parsing database-metadata YAML: " + e.getMessage())
                    .render()
            );
            return Optional.of(errorBlock);
        }
    }

    private HtmlBlock buildHtmlBlock(DatabaseMetadataConfig config, String rawYaml) {
        DatabaseMetadataConfig.TableInfo table = config.getTable();
        String tableName = table != null && table.getName() != null ? table.getName() : "(unnamed)";
        String tableDesc = table != null && table.getDescription() != null ? table.getDescription() : "";
        String datasource = table != null ? table.getDatasource() : null;

        // Header row
        ContainerTag<?> headerRow = tr()
                .with(th().withText("Column"))
                .with(th().withText("Oracle Type"))
                .with(th().withText("H2 Type"))
                .with(th().withText("DB Type"))
                .with(th().withText("Java Type"))
                .with(th().withText("Description"))
                .with(th().withText("Values"));
        var constraints = hasConstraints(config);
        if (constraints) {
            headerRow.with(th().withText("Constraints"));
        }

        // Column rows
        ContainerTag<?> tbody = tbody();
        Map<String, DatabaseMetadataConfig.ColumnConfig> columns =
                config.getColumns() != null ? config.getColumns() : Map.of();

        for (Map.Entry<String, DatabaseMetadataConfig.ColumnConfig> entry : columns.entrySet()) {
            String colName = entry.getKey();
            DatabaseMetadataConfig.ColumnConfig col = entry.getValue();

            ContainerTag<?> valuesCell = buildValuesCell(col);

            tbody.with(tr()
                    .with(td().withClass("db-meta-col-name").withText(colName))
                    .with(td().withText(col.getOracleType() != null ? col.getOracleType() : ""))
                    .with(td().withText(col.getH2Type() != null ? col.getH2Type() : ""))
                    .with(td().withText(col.getDbType() != null ? col.getDbType() : ""))
                    .with(td().withText(col.getJavaType() != null ? col.getJavaType() : ""))
                    .with(td().withText(col.getDescription() != null ? col.getDescription() : ""))
                    .with(valuesCell)
                    .condWith(constraints, td().withText(constraintsOf(config, colName)))
            );
        }

        ContainerTag<?> tableEl = table().withClass("db-meta-table")
                .with(thead().with(headerRow))
                .with(tbody);

        // Title bar
        ContainerTag<?> title = div().withClass("db-meta-title")
                .with(span().withClass("db-meta-table-name").withText("📋 " + tableName))
                .condWith(table != null && "view".equals(table.getType()),
                        span().withClass("db-meta-table-desc").withText(" (view)"))
                .condWith(!tableDesc.isEmpty(),
                        span().withClass("db-meta-table-desc").withText(" · " + tableDesc));

        ContainerTag<?> wrapper = div().withClass("database-metadata-block")
                .with(title)
                .with(tableEl);
        if (!config.getIndexes().isEmpty()) {
            wrapper.with(div().withClass("db-meta-indexes").withText("Indexes: "
                    + config.getIndexes().stream().map(SchemaDiff::describe).collect(Collectors.joining(", "))));
        }
        if (config.getForeignKeys().stream().anyMatch(k -> k.getColumns().size() > 1)) {
            wrapper.with(div().withClass("db-meta-indexes").withText("Foreign keys: "
                    + config.getForeignKeys().stream().map(SchemaDiff::describe).collect(Collectors.joining(", "))));
        }

        // Optional "Check against DB" form
        if (datasource != null && !datasource.isBlank()) {
            String diffDivId = "db-meta-diff-" + tableName.replaceAll("[^a-zA-Z0-9_-]", "_");
            ContainerTag<?> form = form()
                    .attr("hx-post", "/database-metadata/check")
                    .attr("hx-target", "#" + diffDivId)
                    .attr("hx-swap", "innerHTML")
                    .with(input().withType("hidden").withName("datasource").withValue(datasource))
                    .with(input().withType("hidden").withName("yamlContent").withValue(rawYaml))
                    .with(button().withType("submit").withClass("db-meta-check-btn")
                            .withText("Check against DB ▶"));

            wrapper.with(form)
                    .with(div().withId(diffDivId).withClass("db-meta-diff-result"));
        }

        HtmlBlock block = new HtmlBlock();
        block.setLiteral(wrapper.render());
        return block;
    }

    private static boolean hasConstraints(DatabaseMetadataConfig config) {
        return !config.getPrimaryKey().isEmpty() || !config.getForeignKeys().isEmpty()
                || config.getColumns().values().stream()
                .anyMatch(c -> c.getNullable() != null || c.getDefaultValue() != null);
    }

    private static String constraintsOf(DatabaseMetadataConfig config, String column) {
        var result = new ArrayList<String>();
        if (config.getPrimaryKey().stream().anyMatch(column::equalsIgnoreCase)) {
            result.add("PK");
        }
        var details = config.getColumns().get(column);
        if (Boolean.FALSE.equals(details.getNullable())) {
            result.add("NOT NULL");
        }
        // composite keys are listed below the table
        config.getForeignKeys().stream()
                .filter(k -> k.getColumns().size() == 1 && k.getColumns().getFirst().equalsIgnoreCase(column))
                .forEach(k -> result.add("FK " + SchemaDiff.describe(k).substring(column.length()).strip()));
        if (details.getDefaultValue() != null) {
            result.add("default " + details.getDefaultValue());
        }
        return String.join(", ", result);
    }

    private ContainerTag<?> buildValuesCell(DatabaseMetadataConfig.ColumnConfig col) {
        Map<String, String> values = col.getValues();
        if (values == null || values.isEmpty()) {
            return td();
        }
        ContainerTag<?> dl = dl().withClass("db-meta-values");
        for (Map.Entry<String, String> v : values.entrySet()) {
            dl.with(dt().withText(v.getKey()));
            dl.with(dd().withText(v.getValue()));
        }
        return td().with(dl);
    }
}

