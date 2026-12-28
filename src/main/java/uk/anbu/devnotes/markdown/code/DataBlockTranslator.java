package uk.anbu.devnotes.markdown.code;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import j2html.tags.ContainerTag;
import j2html.tags.specialized.TdTag;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.Node;
import org.commonmark.node.FencedCodeBlock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import uk.anbu.devnotes.cash.CurrencyCodes;
import uk.anbu.devnotes.cash.ExchangeRates;
import uk.anbu.devnotes.markdown.code.datablock.ParameterRegistry;
import uk.anbu.devnotes.markdown.code.datablock.YamlCodeblockConfig;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.DatasourceConfigResolver;
import uk.anbu.devnotes.service.EncryptionService;
import uk.anbu.devnotes.service.ExchangeRateService;
import uk.anbu.devnotes.types.CurrencyPair;
import uk.anbu.devnotes.types.MarkdownFile;
import uk.anbu.devnotes.util.FileBasedCache;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.DecimalFormat;
import java.nio.file.Path;
import java.sql.Blob;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;

import static j2html.TagCreator.*;

@Slf4j
@RequiredArgsConstructor
public class DataBlockTranslator {
    private final DatasourceConfigResolver dataSourceConfigResolver;
    private final ConfigService configService;
    private final ParameterRegistry parameterRegistry;
    private final ExchangeRateService exchangeRateService;

    @SneakyThrows
    public Optional<Node> renderDataBlock(String dataConfig, MarkdownFile markdownFile) {
        String mdName = markdownFile == null ? "" : markdownFile.fileName();

        // Parse YAML config
        ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
        YamlCodeblockConfig config;
        try {
            config = yamlMapper.readValue(dataConfig, YamlCodeblockConfig.class);
        } catch (Exception e) {
            ContainerTag<?> err = div().withText("Error parsing data block YAML (" + mdName + "): " + e.getMessage());
            return Optional.of(toHtmlBlock(err));
        }

        var sharedParams = parameterRegistry == null ? Map.<String, Object>of() : parameterRegistry.getAll();
        // Inject exchange-rate version so any rate change busts the cache
        if (exchangeRateService != null) {
            var augmented = new LinkedHashMap<>(sharedParams);
            augmented.put("__exchangeRatesVersion", exchangeRateService.getVersion());
            sharedParams = augmented;
        }
        final Map<String, Object> effectiveParams = sharedParams;
        
        log.debug("=== Rendering data block (file: {}) ===", mdName);
        log.debug("Shared params for block ID: {}", effectiveParams);
        String blockId = config.checksum(effectiveParams);
        log.debug("Computed block ID: {}", blockId);
        
        var html = readCached(markdownFile, config, effectiveParams);
        if (html.isPresent()) {
            log.debug("Using cached output for block ID: {}", blockId);
            return html;
        }

        // Guard: if datasource has an encrypted password but no key is loaded, show warning
        String source = config.getSource();
        if (source != null && !source.isEmpty()) {
            String dataSourceName = source.contains("/") ? source.substring(source.lastIndexOf('/') + 1) : source;
            if (dataSourceConfigResolver != null) {
                ConfigService.DataSourceConfig ds = dataSourceConfigResolver.resolve(dataSourceName);
                if (ds != null && EncryptionService.isEncrypted(ds.password())
                        && !configService.isEncryptionKeySet()) {
                    String returnUrl = markdownFile != null
                            ? "/markdown?filename=" + URLEncoder.encode(markdownFile.fileName(), StandardCharsets.UTF_8)
                            : null;
                    return Optional.of(buildEncKeyNeededBlock(dataSourceName, returnUrl));
                }
            }
        }

        return readAndCache(config, markdownFile, effectiveParams);
    }

    /** Errors are not cached, so the query runs again once the cause has been fixed. */
    private Optional<Node> readAndCache(YamlCodeblockConfig config, MarkdownFile markdownFile,
                                        Map<String, Object> sharedParams) {
        var rendered = directlyRead(config, markdownFile == null ? "" : markdownFile.fileName(), sharedParams);
        if (rendered.cacheable()) {
            saveNodeToCache(rendered.node(), markdownFile, config, sharedParams);
        }
        return Optional.of(rendered.node());
    }

    private record Rendered(Node node, boolean cacheable) {
        static Rendered result(Node node) {
            return new Rendered(node, true);
        }

        static Rendered error(Node node) {
            return new Rendered(node, false);
        }
    }

    private Rendered directlyRead(YamlCodeblockConfig config, String mdName, Map<String, Object> sharedParams) {
        // Resolve datasource
        String source = config.getSource();
        if (source == null || source.isEmpty()) {
            ContainerTag<?> err = div().withText("Error: 'source' not specified in data block (" + mdName + ").");
            return Rendered.error(toHtmlBlock(err));
        }

        // allow source strings like 'database/datasourceName' or just the name
        String dataSourceName = source.contains("/") ? source.substring(source.lastIndexOf('/') + 1) : source;

        ConfigService.DataSourceConfig dsConfig = null;
        if (dataSourceConfigResolver != null) {
            dsConfig = dataSourceConfigResolver.resolve(dataSourceName);
        }

        if (dsConfig == null) {
            ContainerTag<?> err = div()
                    .withText("Error: DataSource '" + dataSourceName + "' not configured (" + mdName + ").");
            return Rendered.error(toHtmlBlock(err));
        }

        // Extract query
        String query = config.getQuery();
        if (query == null || query.isEmpty()) {
            ContainerTag<?> err = div().withText("Error: 'query' not specified in data block (" + mdName + ").");
            return Rendered.error(toHtmlBlock(err));
        }

        // Extract options in a type-safe way
        var options = config.getOptions();
        int limit = configService.getSqlMaxRows() == 0 ? 100 : configService.getSqlMaxRows();
        limit = options == null || options.getRowLimit() == 0 ? limit : options.getRowLimit();
        boolean maxRowsReached = false;
        List<LinkedHashMap<String, Object>> rows;
        try {
            rows = buildDataRows(dsConfig, config, limit + 1, sharedParams);
            if (rows.size() > limit) {
                rows = rows.subList(0, limit);
                maxRowsReached = true;
            }
            cleanNullColumns(rows);
            if (rows.isEmpty() || rows.getFirst().isEmpty()) {
                return Rendered.result(toHtmlBlock(span()));
            }
        } catch (Exception e) {
            return Rendered.error(errorBlock(config, mdName, sharedParams, e.getMessage(), dataSourceName));
        }

        // If columns not provided, infer from first row
        var columns = readColumnsData(config, rows);

        if (columns.size() == 1 && config.isCombineSingleColumn()) {
            return Rendered.result(combineIfSingleColumn(rows, maxRowsReached, config.checksum(sharedParams),
                    sharedParams));
        }


        HtmlBlock node = htmlFallbackTable(config, rows, maxRowsReached, sharedParams);
        return Rendered.result(node);
    }

    private static Node errorBlock(YamlCodeblockConfig config, String mdName,
                                                   Map<String, Object> sharedParams, String errMessage,
                                                   String dataSourceName) {
        String errorMessage = "Error executing query against datasource '" + dataSourceName
            + "' (" + mdName + "): " + errMessage;
        ContainerTag<?> err = div().withClass("data-block-sql-error")
            .with(
                span().withText(errorMessage),
                button().withType("button")
                    .withClass("data-block-retry-btn")
                    .withText("\u21BB Retry")
            );
        String checksum = config.checksum(sharedParams);
        ContainerTag<?> wrapper = div().withClass("data-block")
            .attr("data-datablock-id", checksum)
            .attr("data-datablock-params", jsonStringify(sharedParams))
            .with(err)
            .with(div().withClass("block-id-display")
                    .withText("Block ID: " + checksum));
        return toHtmlBlock(wrapper);
    }

    private static Optional<Node> readCached(MarkdownFile markdownFile, YamlCodeblockConfig config, Map<String, Object> sharedParams) {
        try {
            if (markdownFile != null) {
                String checksum = config.checksum(sharedParams);
                String baseFileName = markdownFile.fullPath().getFileName().toString();
                String fileNameNoExt = baseFileName.replaceFirst("[.][^.]+$", "");
                String generatedFileName = fileNameNoExt + "." + checksum + ".output";
                Path outputFile = markdownFile.fullPath().getParent().resolve(generatedFileName);
                if (outputFile.toFile().exists()) {
                    // Use FileBasedCache helper to read and log
                    // an unreadable file throws, and the query is run again
                    String cached = Files.readString(outputFile);
                    var html = new HtmlBlock();
                    html.setLiteral(addMissingParams(cached, sharedParams));
                    return Optional.of(html);
                }
            }
        } catch (Exception e) {
            log.error("Error checking data block cache", e);
        }
        return Optional.empty();
    }

    /**
     * Combined single-column results used to be cached without their shared parameters, which broke
     * Refresh. Adds them to such a file's content, keeping the cached result.
     */
    private static String addMissingParams(String cached, Map<String, Object> sharedParams) {
        String combinedTable = "<table class=\"data-block-combined\"";
        if (cached.contains("data-datablock-params") || !cached.contains(combinedTable)) {
            return cached;
        }
        String attribute = " data-datablock-params=\""
                + jsonStringify(sharedParams).replace("&", "&amp;").replace("\"", "&quot;") + "\"";
        return cached.replace(combinedTable, combinedTable + attribute);
    }

    private void saveNodeToCache(Node node, MarkdownFile markdownFile, YamlCodeblockConfig config,
                                 Map<String, Object> sharedParams) {
        if (node == null || markdownFile == null || config == null) {
            return;
        }
        if (!(node instanceof HtmlBlock)) {
            return;
        }
        try {
            String checksum = config.checksum(sharedParams);
            String baseFileName = markdownFile.fullPath().getFileName().toString();
            String fileNameNoExt = baseFileName.replaceFirst("[.][^.]+$", "");
            String generatedFileName = fileNameNoExt + "." + checksum + ".output";
            Path outputFile = markdownFile.fullPath().getParent().resolve(generatedFileName);
            FileBasedCache.saveOutput(outputFile, ((HtmlBlock) node).getLiteral());
        } catch (Exception e) {
            log.error("Error saving data block cache", e);
        }
    }


    private static HtmlBlock combineIfSingleColumn(List<LinkedHashMap<String, Object>> rows,
                                                   boolean maxRowsReached, String checksum,
                                                   Map<String, Object> sharedParams) {
        List<String> values = new ArrayList<>();
        String firstColumnName = rows.isEmpty() ? "" : rows.getFirst().keySet().iterator().next();
        for (Map<String, Object> row : rows) {
            values.add(row.get(firstColumnName) == null ? "(null)" : row.get(firstColumnName).toString());
        }

        ContainerTag<?> tbl = table().withClass("data-block-combined")
                .attr("data-datablock-id", checksum)
                .attr("data-datablock-params", jsonStringify(sharedParams))
                .with(
                        tbody().with(
                                tr().with(
                                        th().withClass("column-name").withText(firstColumnName),
                                        td().with(
                                                text(String.join(", ", values)),
                                                span().withClass("data-block-status-span")
                                                        .withText(
                                                                maxRowsReached ? String.format(" ... max limit reached (%d)", rows.size()) : ""
                                                        )
                                        )
                                )
                        ),
                        tfoot().with(
                                tr().withClass("data-block-status-row")
                                        .with(
                                                td().withClass("data-block-status-cell")
                                                        .attr("colspan", String.valueOf(Math.max(1, 2)))
                                                        .withText(String.format("Total: %d", rows.size()))
                                        )
                        )
                );

        var wrapper = div().withClass("data-block")
                .with(tbl)
                .with(div().withClass("block-id-display")
                        .withText("Block ID: " + checksum));
        return toHtmlBlock(wrapper);
    }

    private static void cleanNullColumns(List<LinkedHashMap<String, Object>> rows) {
        var allColumns = new ArrayList<>(rows.isEmpty() ? List.of() : rows.getFirst().keySet());
        for (String col : allColumns) {
            boolean allNull = true;
            for (Map<String, Object> row : rows) {
                if (row.get(col) != null) {
                    allNull = false;
                    break;
                }
            }
            if (allNull) {
                for (Map<String, Object> row : rows) {
                    row.remove(col);
                }
            }
        }
    }

    private static List<String> readColumnsData(YamlCodeblockConfig config, List<LinkedHashMap<String, Object>> rows) {
        var options = config.getOptions();
        List<String> columns = null;
        if (options != null && options.getColumns() != null && !options.getColumns().isEmpty()) {
            columns = new ArrayList<>(options.getColumns());
        }
        if (columns == null) {
            columns = new ArrayList<>();
            if (!rows.isEmpty()) {
                // preserve insertion order from the map
                columns.addAll(rows.getFirst().keySet());
            }
        }
        if (config.getColumnsToExclude() != null && !config.getColumnsToExclude().isEmpty()) {
            columns.removeAll(config.getColumnsToExclude());
        }

        return columns;
    }

    private List<LinkedHashMap<String, Object>> buildDataRows(ConfigService.DataSourceConfig dsConfig,
                                                              YamlCodeblockConfig config, int limit,
                                                              Map<String, Object> sharedParams) {
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setUrl(dsConfig.url());
        ds.setUsername(dsConfig.username());
        ds.setPassword(dsConfig.password());

        var jdbcTemplate = new JdbcTemplate(ds);
        if (limit > 0) {
            jdbcTemplate.setMaxRows(limit);
        }
        var named = new NamedParameterJdbcTemplate(jdbcTemplate);

        MapSqlParameterSource paramSource = buildParameterSource(config, sharedParams);

        var rows = named.queryForStream(config.getQuery(), paramSource,
                (rs, rowNum) -> rowAsMap(config, rs));
        return rows.toList();
    }

    private MapSqlParameterSource buildParameterSource(YamlCodeblockConfig config, Map<String, Object> sharedParams) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        // First, add YAML-local parameters (they take precedence)
        if (config != null && config.getParameters() != null && !config.getParameters().isEmpty()) {
            for (Map.Entry<String, YamlCodeblockConfig.SqlParameter> e : config.getParameters().entrySet()) {
                String name = e.getKey();
                YamlCodeblockConfig.SqlParameter p = e.getValue();
                if (p == null) {
                    continue;
                }
                Object rawValue = p.getValue();
                String type = p.getType();
                try {
                    Object coerced = coerceParameterValue(rawValue, type);
                    int sqlType = mapTypeToSqlType(type);
                    if (sqlType != Types.OTHER) {
                        params.addValue(name, coerced, sqlType);
                    } else {
                        params.addValue(name, coerced);
                    }
                } catch (Exception ex) {
                    // if coercion failed, fall back to string representation
                    params.addValue(name, rawValue == null ? null : rawValue.toString());
                }
            }
        }

        // Merge shared parameters from the registry
        for (Map.Entry<String, Object> se : sharedParams.entrySet()) {
            String name = se.getKey();
            Object rawValue = se.getValue();
            try {
                // Allow registry (shared) values to override YAML-local parameters
                params.addValue(name, rawValue);
            } catch (Exception ex) {
                params.addValue(name, rawValue == null ? null : rawValue.toString());
            }
        }

        return params;
    }

    private static Object coerceParameterValue(Object rawValue, String type) {
        if (rawValue == null) return null;
        if (type == null || type.isBlank()) return rawValue;
        String t = type.trim().toLowerCase(Locale.ROOT);
        if (rawValue instanceof Number) {
            var n = (Number) rawValue;
            switch (t) {
                case "int":
                case "integer":
                case "short":
                case "tinyint":
                    return n.intValue();
                case "long":
                case "bigint":
                    return n.longValue();
                case "double":
                case "float":
                case "real":
                    return n.doubleValue();
                case "bigdecimal":
                case "decimal":
                    return BigDecimal.valueOf(n.doubleValue());
                default:
                    return rawValue;
            }
        }
        String s = rawValue.toString();
        switch (t) {
            case "int":
            case "integer":
            case "short":
            case "tinyint":
                return Integer.parseInt(s);
            case "long":
            case "bigint":
                return Long.parseLong(s);
            case "double":
            case "float":
            case "real":
                return Double.parseDouble(s);
            case "bigdecimal":
            case "decimal":
                return new BigDecimal(s);
            case "boolean":
            case "bool":
                return Boolean.parseBoolean(s);
            case "string":
            case "varchar":
            case "text":
                return s;
            case "date":
                try {
                    LocalDate ld = LocalDate.parse(s);
                    return Date.valueOf(ld);
                } catch (DateTimeParseException ex) {
                    throw new IllegalArgumentException("Invalid date format for parameter: " + s);
                }
            case "timestamp":
            case "datetime":
                try {
                    // Try parse as LocalDateTime first, then LocalDate
                    LocalDateTime ldt = LocalDateTime.parse(s);
                    return Timestamp.valueOf(ldt);
                } catch (DateTimeParseException ex) {
                    try {
                        LocalDate ld2 = LocalDate.parse(s);
                        return Timestamp.valueOf(ld2.atStartOfDay());
                    } catch (DateTimeParseException ex2) {
                        throw new IllegalArgumentException("Invalid timestamp format for parameter: " + s);
                    }
                }
            default:
                return rawValue;
        }
    }

    private static int mapTypeToSqlType(String type) {
        if (type == null || type.isBlank()) return Types.OTHER;
        String t = type.trim().toLowerCase(Locale.ROOT);
        return switch (t) {
            case "int", "integer", "short", "tinyint" -> Types.INTEGER;
            case "long", "bigint" -> Types.BIGINT;
            case "double", "float", "real" -> Types.DOUBLE;
            case "bigdecimal", "decimal" -> Types.DECIMAL;
            case "boolean", "bool" -> Types.BOOLEAN;
            case "string", "varchar", "text" -> Types.VARCHAR;
            case "date" -> Types.DATE;
            case "timestamp", "datetime" -> Types.TIMESTAMP;
            case "blob" -> Types.BLOB;
            default -> Types.OTHER;
        };
    }

    private static LinkedHashMap<String, Object> rowAsMap(YamlCodeblockConfig config,
                                                          ResultSet rs) throws SQLException {
        var map = new LinkedHashMap<String, Object>();
        var meta = rs.getMetaData();
        var columnsToExclude = config.getColumnsToExclude().stream()
                .map(String::toUpperCase)
                .toList();
        var columnsToSelect = config.getOptions() != null && config.getOptions().getColumns() != null
                ? config.getOptions().getColumns().stream().map(String::toUpperCase).toList()
                : null;
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            String columnName = meta.getColumnLabel(i);
            if (columnsToExclude.contains(columnName.toUpperCase())) {
                continue;
            }
            if (columnsToSelect != null && !columnsToSelect.contains(columnName.toUpperCase())) {
                continue;
            }

            Object value = rs.getObject(i);
            map.put(columnName, value);
        }
        return map;
    }

    private static HtmlBlock htmlFallbackTable(YamlCodeblockConfig config,
                                               List<LinkedHashMap<String, Object>> rows,
                                               boolean maxRowsReached,
                                               Map<String, Object> sharedParams) {
        if (config.isTranspose()) {
            return transposedViewTable(config, rows, maxRowsReached, sharedParams);
        }
        var tableTag = table()
                .attr("data-datablock-id", config.checksum(sharedParams))
                .attr("data-datablock-params", jsonStringify(sharedParams))
                .withClass("data-block-table");

        var columns = rows.getFirst().keySet();
        // thead
        var header = config.getHeader() == null ? "" : config.getHeader();
        ContainerTag<?> theadTag = thead();
        if (!header.isEmpty()) {
            theadTag.with(tr().with(
                    th()
                            .withClass("data-block-header-cell")
                            .attr("colspan", String.valueOf(Math.max(1, columns.size()))).withText(header))
            );
        }
        ContainerTag<?> headerRow = tr();
        for (String col : columns) {
            headerRow.with(th().withText(col));
        }
        theadTag.with(headerRow);

        // tbody
        ContainerTag<?> tbodyTag = tbody();
        for (Map<String, Object> row : rows) {
            ContainerTag<?> rowTag = tr().withClass("data-block-data-row");
            for (String col : columns) {
                rowTag.with(createTdTag(col, row, config.getColumnFormats()));
            }
            tbodyTag.with(rowTag);
        }

        var tfootTag = tfoot();
        if (maxRowsReached) {
            tfootTag.with(tr()
                    .withClass("data-block-status-row")
                    .with(
                            td().withClass("data-block-status-cell")
                                    .attr("colspan", String.valueOf(Math.max(1, columns.size())))
                                    .withText(String.format("... max limit reached (%d rows)", rows.size()))
                    ));
        } else {
            if (!config.isHideRowCount() && rows.size() >= config.getHideRowCountWhenLessThan()) {
                tfootTag.with(tr().withClass("data-block-status-row")
                        .with(
                                td().withClass("data-block-status-cell")
                                        .attr("colspan", String.valueOf(Math.max(1, columns.size())))
                                        .withText(String.format("Total rows: %d", rows.size()))
                        ));
            }
        }

        ContainerTag<?> wrapper = div().withClass("data-block")
                .with(tableTag.with(theadTag, tbodyTag, tfootTag))
                .with(div().withClass("block-id-display")
                        .withText("Block ID: " + config.checksum(sharedParams)));
        return toHtmlBlock(wrapper);
    }

    private static HtmlBlock transposedViewTable(YamlCodeblockConfig config,
                                                 List<LinkedHashMap<String, Object>> rows,
                                                 boolean maxRowsReached,
                                                 Map<String, Object> sharedParams) {
        var tableTag = table()
                .attr("data-datablock-id", config.checksum(sharedParams))
                .attr("data-datablock-params", jsonStringify(sharedParams))
                .withClasses("data-block-table", "transpose");
        var columns = rows.getFirst().keySet();
        for (String col : columns) {
            ContainerTag<?> rowTag = tr().withClass("data-block-data-row");
            rowTag.with(th().withText(col));
            for (Map<String, Object> row : rows) {
                rowTag.with(createTdTag(col, row, config.getColumnFormats()));
            }
            tableTag.with(rowTag);
        }
        if (maxRowsReached) {
            tableTag.with(tr()
                    .withClass("data-block-status-row")
                    .with(
                            td().withClass("data-block-status-cell")
                                    .attr("colspan", String.valueOf(Math.max(1, rows.size() + 1)))
                                    .withText(String.format("... max limit reached (%d rows)", rows.size()))
                    ));
        } else {
            if (!config.isHideRowCount() && rows.size() >= config.getHideRowCountWhenLessThan()) {
                tableTag.with(tr().withClass("data-block-status-row")
                        .with(
                                td().withClass("data-block-status-cell")
                                        .attr("colspan", String.valueOf(Math.max(1, rows.size() + 1)))
                                        .withText(String.format("Total rows: %d", rows.size()))
                        ));
            }
        }
        var dataBlock = div().withClass("data-block")
            .with(tableTag)
            .with(div().withClass("block-id-display")
                    .withText("Block ID: " + config.checksum(sharedParams)));
        return toHtmlBlock(dataBlock);
    }

    private static String jsonStringify(Map<String, Object> sharedParams) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            return mapper.writeValueAsString(sharedParams);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static TdTag createTdTag(String col, Map<String, Object> row,
                                      Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        Object v = row.get(col);

        // Currency-symbol column conversion
        Optional<String> targetCurrency = resolveTargetCurrency(col);
        if (targetCurrency.isPresent() && v != null && !v.toString().isBlank()) {
            return convertAndRenderCurrencyCell(v.toString(), targetCurrency.get(), col, columnFormats);
        }

        boolean dataIsNumber = false;
        var dataCellText = v == null ? "(null)" : v.toString();
        if (v instanceof Number) {
            dataIsNumber = true;
            // Look up format config case-insensitively
            YamlCodeblockConfig.ColumnFormatConfig fmt = findFormatConfig(col, columnFormats);
            if (fmt != null && fmt.getNumberFormat() != null && !fmt.getNumberFormat().isBlank()) {
                try {
                    dataCellText = new DecimalFormat(fmt.getNumberFormat()).format(((Number) v).doubleValue());
                } catch (Exception e) {
                    log.warn("Invalid number-format pattern '{}' for column '{}': {}", fmt.getNumberFormat(), col, e.getMessage());
                    dataCellText = v.toString();
                }
            } else if (v instanceof java.math.BigDecimal || v instanceof Double || v instanceof Float) {
                dataCellText = String.format("%,.2f", ((Number) v).doubleValue());
            }
        }
        if (v instanceof Blob blob) {
            try {
                dataCellText = String.format("<blob, %d bytes>", blob.length());
            } catch (SQLException e) {
                dataCellText = "<blob>";
            }
        }
        var dataCell = td().withText(dataCellText);
        if (dataIsNumber) {
            dataCell.withClass("data-block-number");
        }
        return dataCell;
    }

    /**
     * Maps a column-name prefix to the target ISO 4217 currency code.
     * <ul>
     *   <li>{@code $...} → USD</li>
     *   <li>{@code £...} → GBP</li>
     *   <li>{@code €...} → EUR</li>
     * </ul>
     */
    public static Optional<String> resolveTargetCurrency(String col) {
        if (col == null || col.isEmpty()) return Optional.empty();
        char first = col.charAt(0);
        return switch (first) {
            case '$' -> Optional.of("USD");
            case '\u00A3' -> Optional.of("GBP");
            case '\u20AC' -> Optional.of("EUR");
            default -> Optional.empty();
        };
    }

    /**
     * Parses and converts a currency-column raw value ({@code "SRC_ISO amount"}) to the target
     * ISO 4217 currency using the in-memory {@link ExchangeRates} map.
     *
     * <p>Returns an empty {@link Optional} when the value is malformed, the source ISO code is
     * unknown, or no exchange rate is configured for the pair.  Shared by both the HTML renderer
     * and the Excel export path so both surfaces apply identical conversion logic.
     */
    public static Optional<BigDecimal> convertCurrencyValue(String rawValue, String targetCurrency) {
        if (rawValue == null || rawValue.isBlank()) return Optional.empty();
        int spaceIdx = rawValue.indexOf(' ');
        if (spaceIdx <= 0 || spaceIdx == rawValue.length() - 1) return Optional.empty();

        String srcCurrency = rawValue.substring(0, spaceIdx).trim().toUpperCase();
        String amountStr   = rawValue.substring(spaceIdx + 1).trim();

        if (!CurrencyCodes.isValidCurrencyCode(srcCurrency)) return Optional.empty();

        BigDecimal amount;
        try {
            amount = new BigDecimal(amountStr);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }

        if (srcCurrency.equals(targetCurrency)) return Optional.of(amount);

        Optional<Double> rate = ExchangeRates.getExchangeRate(new CurrencyPair(srcCurrency, targetCurrency));
        return rate.map(r -> amount.multiply(BigDecimal.valueOf(r)));
    }

    private static TdTag convertAndRenderCurrencyCell(String rawValue, String targetCurrency,
                                                      String col,
                                                      Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        // 1. Split on first space
        int spaceIdx = rawValue.indexOf(' ');
        if (spaceIdx <= 0 || spaceIdx == rawValue.length() - 1) {
            return td().withClass("data-block-currency-error").withText(rawValue);
        }
        String srcCurrency = rawValue.substring(0, spaceIdx).trim().toUpperCase();
        String amountStr = rawValue.substring(spaceIdx + 1).trim();

        if (!CurrencyCodes.isValidCurrencyCode(srcCurrency)) {
            return td().withClass("data-block-currency-error").withText(rawValue);
        }

        // 2. Parse amount as BigDecimal (supports negatives)
        BigDecimal amount;
        try {
            amount = new BigDecimal(amountStr);
        } catch (NumberFormatException e) {
            return td().withClass("data-block-currency-error").withText(rawValue);
        }

        // 3. Same currency – no conversion needed
        BigDecimal converted;
        if (srcCurrency.equals(targetCurrency)) {
            converted = amount;
        } else {
            // 4. Look up exchange rate
            Optional<Double> rate = ExchangeRates.getExchangeRate(new CurrencyPair(srcCurrency, targetCurrency));
            if (rate.isEmpty()) {
                String tooltip = "No exchange rate configured for " + srcCurrency + "/" + targetCurrency;
                return td().withClass("data-block-no-rate")
                        .attr("title", tooltip)
                        .withText(rawValue);
            }
            converted = amount.multiply(BigDecimal.valueOf(rate.get()));
        }

        // 5. Apply number-format from columnFormats if present
        YamlCodeblockConfig.ColumnFormatConfig fmt = findFormatConfig(col, columnFormats);
        String formatted;
        if (fmt != null && fmt.getNumberFormat() != null && !fmt.getNumberFormat().isBlank()) {
            try {
                formatted = new DecimalFormat(fmt.getNumberFormat()).format(converted.doubleValue());
            } catch (Exception e) {
                log.warn("Invalid number-format '{}' for column '{}': {}", fmt.getNumberFormat(), col, e.getMessage());
                formatted = new DecimalFormat("#,##0.00").format(converted.doubleValue());
            }
        } else {
            formatted = new DecimalFormat("#,##0.00").format(converted.doubleValue());
        }

        // 6. Return td with class data-block-number
        return td().withClass("data-block-number").withText(formatted);
    }

    /**
     * Finds a {@link YamlCodeblockConfig.ColumnFormatConfig} for the given column name,
     * matching case-insensitively against the keys of the format map.
     */
    private static YamlCodeblockConfig.ColumnFormatConfig findFormatConfig(
            String col, Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        if (columnFormats == null || columnFormats.isEmpty()) return null;
        // Try exact match first, then case-insensitive
        YamlCodeblockConfig.ColumnFormatConfig exact = columnFormats.get(col);
        if (exact != null) return exact;
        for (Map.Entry<String, YamlCodeblockConfig.ColumnFormatConfig> entry : columnFormats.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(col)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static HtmlBlock toHtmlBlock(ContainerTag<?> tag) {
        var html = new HtmlBlock();
        html.setLiteral(tag.render());
        return html;
    }

    private static HtmlBlock buildEncKeyNeededBlock(String dsName, String returnUrl) {
        String href = "/config/encryption-key"
                + (returnUrl != null && !returnUrl.isBlank()
                   ? "?returnTo=" + URLEncoder.encode(returnUrl, StandardCharsets.UTF_8)
                   : "");
        ContainerTag<?> warning = div().withClass("enc-key-needed")
                .with(
                        i().withClass("fas fa-lock"),
                        text(" Datasource '" + dsName + "' has an encrypted password. "),
                        a("Enter encryption key").withHref(href)
                );
        return toHtmlBlock(warning);
    }

    /**
     * Executes the query for the given config without any row limit, streaming results through the
     * provided {@link org.springframework.jdbc.core.ResultSetExtractor}.  Intended for export
     * operations where all rows are needed and memory must be managed by the caller.
     */
    public <T> T executeQueryForExport(YamlCodeblockConfig config, Map<String, Object> sharedParams,
                                       org.springframework.jdbc.core.ResultSetExtractor<T> extractor) {
        String source = config.getSource();
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("'source' not specified in data block.");
        }
        String dataSourceName = source.contains("/")
                ? source.substring(source.lastIndexOf('/') + 1) : source;
        ConfigService.DataSourceConfig dsConfig = dataSourceConfigResolver == null ? null
                : dataSourceConfigResolver.resolve(dataSourceName);
        if (dsConfig == null) {
            throw new IllegalArgumentException("DataSource '" + dataSourceName + "' not configured.");
        }
        DriverManagerDataSource ds = new DriverManagerDataSource();
        ds.setUrl(dsConfig.url());
        ds.setUsername(dsConfig.username());
        ds.setPassword(dsConfig.password());

        var jdbcTemplate = new JdbcTemplate(ds);
        var named = new NamedParameterJdbcTemplate(jdbcTemplate);
        MapSqlParameterSource paramSource = buildParameterSource(config, sharedParams);
        return named.query(config.getQuery(), paramSource, extractor);
    }

    @SneakyThrows
    public Optional<Node> renderDataBlockFreshFromYaml(String dataConfig, MarkdownFile markdownFile,
                                                       Map<String, Object> sharedParams) {
        ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
        try {
            YamlCodeblockConfig config = yamlMapper.readValue(dataConfig, YamlCodeblockConfig.class);
            return readAndCache(config, markdownFile, sharedParams);
        } catch (Exception e) {
            ContainerTag<?> err = div().withText("Error parsing data block YAML for refresh: " + e.getMessage());
            return Optional.of(toHtmlBlock(err));
        }
    }

    /** Deletes the on-disk cache file for the given checksum, if it exists. */
    public static void deleteCache(MarkdownFile markdownFile, String checksum) {
        if (markdownFile == null || checksum == null) return;
        try {
            var baseFileName = markdownFile.fullPath().getFileName().toString();
            var fileNameNoExt = baseFileName.replaceFirst("[.][^.]+$", "");
            var cacheFile = markdownFile.fullPath().getParent()
                    .resolve(fileNameNoExt + "." + checksum + ".output");
            Files.deleteIfExists(cacheFile);
        } catch (Exception e) {
            log.warn("Could not delete data block cache for checksum {}", checksum, e);
        }
    }

    public static String reconstructFence(FencedCodeBlock fcb) {
        String indent = " ".repeat(fcb.getFenceIndent());
        int fenceLen = fcb.getOpeningFenceLength() != null ? fcb.getOpeningFenceLength() : 3;
        String fenceMarker = fcb.getFenceCharacter().repeat(fenceLen);
        String info = fcb.getInfo() != null ? fcb.getInfo() : "";
        return indent + fenceMarker + info + "\n" + fcb.getLiteral() + indent + fenceMarker + "\n";
    }
}
