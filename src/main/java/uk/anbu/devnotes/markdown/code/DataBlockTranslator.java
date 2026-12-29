package uk.anbu.devnotes.markdown.code;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import j2html.tags.ContainerTag;
import j2html.tags.DomContent;
import j2html.tags.specialized.TdTag;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.Node;
import org.commonmark.node.FencedCodeBlock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import uk.anbu.devnotes.cash.CurrencyCodes;
import uk.anbu.devnotes.cash.ExchangeRates;
import uk.anbu.devnotes.markdown.code.datablock.ColumnFormatter;
import uk.anbu.devnotes.markdown.code.datablock.DataResult;
import uk.anbu.devnotes.markdown.code.datablock.DataResult.BlobSize;
import uk.anbu.devnotes.markdown.code.datablock.DataResultStore;
import uk.anbu.devnotes.mdtransform.block.ParameterRegistry;
import uk.anbu.devnotes.markdown.code.datablock.QueryParameters;
import uk.anbu.devnotes.markdown.code.datablock.YamlCodeblockConfig;
import uk.anbu.devnotes.service.ConfigService;
import uk.anbu.devnotes.service.DatasourceConfigResolver;
import uk.anbu.devnotes.service.DatasourceConnections;
import uk.anbu.devnotes.service.EncryptionService;
import uk.anbu.devnotes.service.ExchangeRateService;
import uk.anbu.devnotes.types.CurrencyPair;
import uk.anbu.devnotes.types.MarkdownFile;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import javax.sql.DataSource;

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
        
        var cached = DataResultStore.read(markdownFile, cacheKey(config, effectiveParams));
        if (cached.isPresent()) {
            log.debug("Using cached rows for block ID: {}", blockId);
            return Optional.of(render(config, cached.get(), effectiveParams));
        }

        // Guard: if datasource has an encrypted password but no key is loaded, show warning
        var locked = lockedDatasource(config);
        if (locked.isPresent()) {
            String returnUrl = markdownFile != null
                    ? "/markdown?filename=" + URLEncoder.encode(markdownFile.fileName(), StandardCharsets.UTF_8)
                    : null;
            return Optional.of(buildEncKeyNeededBlock(locked.get(), returnUrl));
        }

        return queryAndRender(config, markdownFile, effectiveParams);
    }

    /** The name of the block's datasource, when its password cannot be decrypted yet. */
    public Optional<String> lockedDatasource(YamlCodeblockConfig config) {
        String source = config.getSource();
        if (source == null || source.isEmpty() || dataSourceConfigResolver == null) {
            return Optional.empty();
        }
        String dataSourceName = dataSourceName(source);
        ConfigService.DataSourceConfig ds = dataSourceConfigResolver.resolve(dataSourceName);
        return ds != null && EncryptionService.isEncrypted(ds.password()) && !configService.isEncryptionKeySet()
                ? Optional.of(dataSourceName) : Optional.empty();
    }

    /** Source strings may be 'database/datasourceName' or just the name. */
    private static String dataSourceName(String source) {
        return source.substring(source.lastIndexOf('/') + 1);
    }

    private int rowLimit(YamlCodeblockConfig config) {
        var options = config.getOptions();
        int limit = configService.getSqlMaxRows() == 0 ? 100 : configService.getSqlMaxRows();
        return options == null || options.getRowLimit() == 0 ? limit : options.getRowLimit();
    }

    private String cacheKey(YamlCodeblockConfig config, Map<String, Object> sharedParams) {
        return DataResultStore.key(config, sharedParams, rowLimit(config));
    }

    /** The rows cached for the block with these values, if any. */
    public Optional<DataResult> cached(YamlCodeblockConfig config, MarkdownFile markdownFile,
                                       Map<String, Object> sharedParams) {
        return DataResultStore.read(markdownFile, cacheKey(config, sharedParams));
    }

    /**
     * The block's rows, from the cache unless a refresh is asked for. The block must name a configured
     * datasource and a query.
     *
     * @param readOnly run the query in a transaction that is read-only where the driver allows, and
     *                 always rolled back
     */
    public DataResult fetch(YamlCodeblockConfig config, MarkdownFile markdownFile,
                            Map<String, Object> sharedParams, boolean refresh, boolean readOnly) {
        String key = cacheKey(config, sharedParams);
        if (!refresh) {
            var cached = DataResultStore.read(markdownFile, key);
            if (cached.isPresent()) {
                return cached.get();
            }
        }
        var dsConfig = dataSourceConfigResolver.resolve(dataSourceName(config.getSource()));
        int limit = rowLimit(config);
        var queried = runQuery(dsConfig, config, limit + 1, sharedParams, readOnly);
        var rows = queried.rows();
        var truncated = rows.size() > limit;
        var result = DataResult.of(queried.columns(), truncated ? rows.subList(0, limit) : rows, truncated);
        DataResultStore.write(markdownFile, key, result);
        return result;
    }

    /** Runs the query again. Errors are not cached, so it also runs again once the cause is fixed. */
    private Optional<Node> queryAndRender(YamlCodeblockConfig config, MarkdownFile markdownFile,
                                          Map<String, Object> sharedParams) {
        String mdName = markdownFile == null ? "" : markdownFile.fileName();
        String source = config.getSource();
        if (source == null || source.isEmpty()) {
            return errorText("Error: 'source' not specified in data block (" + mdName + ").");
        }
        String dataSourceName = dataSourceName(source);
        if (dataSourceConfigResolver == null || dataSourceConfigResolver.resolve(dataSourceName) == null) {
            return errorText("Error: DataSource '" + dataSourceName + "' not configured (" + mdName + ").");
        }
        if (config.getQuery() == null || config.getQuery().isEmpty()) {
            return errorText("Error: 'query' not specified in data block (" + mdName + ").");
        }
        try {
            return Optional.of(render(config, fetch(config, markdownFile, sharedParams, true, false),
                    sharedParams));
        } catch (Exception e) {
            return Optional.of(errorBlock(config, mdName, sharedParams, e.getMessage(), dataSourceName));
        }
    }

    private static Optional<Node> errorText(String message) {
        return Optional.of(toHtmlBlock(div().withText(message)));
    }

    private static Node render(YamlCodeblockConfig config, DataResult result, Map<String, Object> sharedParams) {
        var rows = result.toRows();
        boolean maxRowsReached = result.truncated();
        var visible = nonNullColumns(rows);
        if (visible.isEmpty()) {
            return toHtmlBlock(span());
        }

        // If columns not provided, infer from first row
        var columns = readColumnsData(config, visible);

        // a column with its own formatter needs a cell for each value
        if (columns.size() == 1 && config.isCombineSingleColumn()
                && !hasCustomFormat(visible.getFirst(), config.getColumnFormats())) {
            return combineIfSingleColumn(rows, maxRowsReached, config.checksum(sharedParams), sharedParams);
        }

        return htmlFallbackTable(config, visible, rows, maxRowsReached, sharedParams);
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

    /** The columns with a value in some row. The others are not shown. */
    private static List<String> nonNullColumns(List<LinkedHashMap<String, Object>> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        return rows.getFirst().keySet().stream()
                .filter(col -> rows.stream().anyMatch(row -> row.get(col) != null))
                .toList();
    }

    private static boolean hasCustomFormat(String col,
                                           Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        var fmt = findFormatConfig(col, columnFormats);
        return fmt != null && (isSet(fmt.getTemplate()) || isSet(fmt.getLink()) || isSet(fmt.getFormat()));
    }

    private static boolean isSet(String setting) {
        return setting != null && !setting.isBlank();
    }

    private static List<String> readColumnsData(YamlCodeblockConfig config, List<String> visible) {
        var options = config.getOptions();
        List<String> columns = null;
        if (options != null && options.getColumns() != null && !options.getColumns().isEmpty()) {
            columns = new ArrayList<>(options.getColumns());
        }
        if (columns == null) {
            columns = new ArrayList<>(visible);
        }
        if (config.getColumnsToExclude() != null && !config.getColumnsToExclude().isEmpty()) {
            columns.removeAll(config.getColumnsToExclude());
        }

        return columns;
    }

    /** The shown columns, by name with their declared type, and the rows. */
    private record Queried(Map<String, String> columns, List<LinkedHashMap<String, Object>> rows) {
    }

    private Queried runQuery(ConfigService.DataSourceConfig dsConfig, YamlCodeblockConfig config, int maxRows,
                             Map<String, Object> sharedParams, boolean readOnly) {
        try {
            return DatasourceConnections.run(dsConfig, readOnly, connection ->
                    query(new SingleConnectionDataSource(connection, true), config, maxRows, sharedParams));
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    private static Queried query(DataSource ds, YamlCodeblockConfig config, int maxRows,
                                 Map<String, Object> sharedParams) {
        var jdbcTemplate = new JdbcTemplate(ds);
        if (maxRows > 0) {
            jdbcTemplate.setMaxRows(maxRows);
        }
        var named = new NamedParameterJdbcTemplate(jdbcTemplate);
        ResultSetExtractor<Queried> extractor = rs -> {
            var meta = rs.getMetaData();
            var columns = new LinkedHashMap<String, String>();
            for (int i = 1; i <= meta.getColumnCount(); i++) {
                if (isShown(config, meta.getColumnLabel(i))) {
                    columns.put(meta.getColumnLabel(i), DataResult.typeOfSql(meta.getColumnType(i)));
                }
            }
            var rows = new ArrayList<LinkedHashMap<String, Object>>();
            while (rs.next()) {
                // lobs can only be read while the connection is open
                rows.add(readLobs(rowAsMap(config, rs)));
            }
            return new Queried(columns, rows);
        };
        return named.query(config.getQuery(), QueryParameters.source(config, sharedParams), extractor);
    }

    private static LinkedHashMap<String, Object> readLobs(LinkedHashMap<String, Object> row) {
        row.replaceAll((column, value) -> {
            try {
                if (value instanceof Blob blob) {
                    return new BlobSize(blob.length());
                }
                if (value instanceof Clob clob) {
                    return clob.getSubString(1, (int) Math.min(clob.length(), Integer.MAX_VALUE));
                }
                return value;
            } catch (SQLException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        });
        return row;
    }

    /** Whether the block's column settings let the column be shown. */
    private static boolean isShown(YamlCodeblockConfig config, String column) {
        if (config.getColumnsToExclude().stream().anyMatch(column::equalsIgnoreCase)) {
            return false;
        }
        var selected = config.getOptions() == null ? null : config.getOptions().getColumns();
        return selected == null || selected.stream().anyMatch(column::equalsIgnoreCase);
    }

    private static LinkedHashMap<String, Object> rowAsMap(YamlCodeblockConfig config,
                                                          ResultSet rs) throws SQLException {
        var map = new LinkedHashMap<String, Object>();
        var meta = rs.getMetaData();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            String columnName = meta.getColumnLabel(i);
            if (!isShown(config, columnName)) {
                continue;
            }

            Object value = rs.getObject(i);
            map.put(columnName, value);
        }
        return map;
    }

    private static HtmlBlock htmlFallbackTable(YamlCodeblockConfig config,
                                               List<String> columns,
                                               List<LinkedHashMap<String, Object>> rows,
                                               boolean maxRowsReached,
                                               Map<String, Object> sharedParams) {
        if (config.isTranspose()) {
            return transposedViewTable(config, columns, rows, maxRowsReached, sharedParams);
        }
        var tableTag = table()
                .attr("data-datablock-id", config.checksum(sharedParams))
                .attr("data-datablock-params", jsonStringify(sharedParams))
                .withClass("data-block-table");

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
                                                 List<String> columns,
                                                 List<LinkedHashMap<String, Object>> rows,
                                                 boolean maxRowsReached,
                                                 Map<String, Object> sharedParams) {
        var tableTag = table()
                .attr("data-datablock-id", config.checksum(sharedParams))
                .attr("data-datablock-params", jsonStringify(sharedParams))
                .withClasses("data-block-table", "transpose");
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

    /** How one value is shown: its text, and the CSS class and tooltip of its cell, if any. */
    public record Cell(String text, String cssClass, String title, String href, boolean preformatted) {
        Cell(String text, String cssClass, String title) {
            this(text, cssClass, title, null, false);
        }
    }

    private static TdTag createTdTag(String col, Map<String, Object> row,
                                      Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        var cell = rowCell(col, row, columnFormats);
        var tag = td();
        DomContent content = cell.preformatted()
                ? pre(cell.text()).withClass("data-block-json")
                : text(cell.text());
        tag.with(cell.href() == null ? content
                : a().withHref(cell.href()).withTarget("_blank").withRel("noopener noreferrer").with(content));
        if (cell.cssClass() != null) {
            tag.withClass(cell.cssClass());
        }
        if (cell.title() != null) {
            tag.attr("title", cell.title());
        }
        return tag;
    }

    /** The column's cell in this row, with its template, link and format applied. */
    public static Cell rowCell(String col, Map<String, ?> row,
                            Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        Object v = row.get(col);
        var plain = cell(col, v, columnFormats);
        var fmt = findFormatConfig(col, columnFormats);
        if (fmt == null || v == null || v instanceof BlobSize) {
            return plain;
        }

        var text = plain.text();
        if (isSet(fmt.getTemplate())) {
            text = ColumnFormatter.template(fmt.getTemplate(), name -> columnNamed(name, col, row)
                    .map(other -> other.equals(col) ? plain.text()
                            : row.get(other) == null ? "" : cell(other, row.get(other), columnFormats).text()));
        }
        var pretty = "json-pretty".equalsIgnoreCase(fmt.getFormat())
                ? ColumnFormatter.prettyJson(text)
                : Optional.<String>empty();
        var href = isSet(fmt.getLink())
                ? ColumnFormatter.link(fmt.getLink(), name -> columnNamed(name, col, row)
                        .map(other -> asWritten(row.get(other)))).orElse(null)
                : null;
        return new Cell(pretty.orElse(text), plain.cssClass(), plain.title(), href, pretty.isPresent());
    }

    /** The column a placeholder names: {@code value} is the column being formatted. */
    private static Optional<String> columnNamed(String name, String col, Map<String, ?> row) {
        if ("value".equalsIgnoreCase(name)) {
            return Optional.of(col);
        }
        return row.keySet().stream().filter(name::equalsIgnoreCase).findFirst();
    }

    private static String asWritten(Object value) {
        if (value == null) {
            return "";
        }
        return value instanceof Number ? new BigDecimal(value.toString()).toPlainString() : value.toString();
    }

    public static Cell cell(String col, Object v,
                                  Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        // Currency-symbol column conversion
        Optional<String> targetCurrency = resolveTargetCurrency(col);
        if (targetCurrency.isPresent() && v != null && !v.toString().isBlank()) {
            return currencyCell(v.toString(), targetCurrency.get(), col, columnFormats);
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
        return new Cell(dataCellText, dataIsNumber ? "data-block-number" : null, null);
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
     * the data page API and the Excel export path so both surfaces apply identical conversion logic.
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

    private static Cell currencyCell(String rawValue, String targetCurrency, String col,
                                     Map<String, YamlCodeblockConfig.ColumnFormatConfig> columnFormats) {
        var converted = convertCurrencyValue(rawValue, targetCurrency);
        if (converted.isEmpty()) {
            var source = sourceCurrency(rawValue);
            return source.isPresent()
                    ? new Cell(rawValue, "data-block-no-rate",
                            "No exchange rate configured for " + source.get() + "/" + targetCurrency)
                    : new Cell(rawValue, "data-block-currency-error", null);
        }

        // Apply number-format from columnFormats if present
        YamlCodeblockConfig.ColumnFormatConfig fmt = findFormatConfig(col, columnFormats);
        String formatted;
        if (fmt != null && fmt.getNumberFormat() != null && !fmt.getNumberFormat().isBlank()) {
            try {
                formatted = new DecimalFormat(fmt.getNumberFormat()).format(converted.get().doubleValue());
            } catch (Exception e) {
                log.warn("Invalid number-format '{}' for column '{}': {}", fmt.getNumberFormat(), col, e.getMessage());
                formatted = new DecimalFormat("#,##0.00").format(converted.get().doubleValue());
            }
        } else {
            formatted = new DecimalFormat("#,##0.00").format(converted.get().doubleValue());
        }
        return new Cell(formatted, "data-block-number", null);
    }

    /** The currency of a well formed {@code "ISO amount"} value. */
    private static Optional<String> sourceCurrency(String rawValue) {
        int spaceIdx = rawValue.indexOf(' ');
        if (spaceIdx <= 0 || spaceIdx == rawValue.length() - 1) {
            return Optional.empty();
        }
        String currency = rawValue.substring(0, spaceIdx).trim().toUpperCase();
        try {
            new BigDecimal(rawValue.substring(spaceIdx + 1).trim());
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        return CurrencyCodes.isValidCurrencyCode(currency) ? Optional.of(currency) : Optional.empty();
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
        var paramSource = QueryParameters.source(config, sharedParams);
        try {
            return DatasourceConnections.run(dsConfig, false, connection -> new NamedParameterJdbcTemplate(
                    new SingleConnectionDataSource(connection, true))
                    .query(config.getQuery(), paramSource, extractor));
        } catch (SQLException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    @SneakyThrows
    public Optional<Node> renderDataBlockFreshFromYaml(String dataConfig, MarkdownFile markdownFile,
                                                       Map<String, Object> sharedParams) {
        ObjectMapper yamlMapper = new ObjectMapper(new YAMLFactory());
        try {
            YamlCodeblockConfig config = yamlMapper.readValue(dataConfig, YamlCodeblockConfig.class);
            return queryAndRender(config, markdownFile, sharedParams);
        } catch (Exception e) {
            ContainerTag<?> err = div().withText("Error parsing data block YAML for refresh: " + e.getMessage());
            return Optional.of(toHtmlBlock(err));
        }
    }

    /** Deletes the block's cached rows, if any. */
    public void deleteCache(MarkdownFile markdownFile, YamlCodeblockConfig config,
                            Map<String, Object> sharedParams) {
        DataResultStore.delete(markdownFile, cacheKey(config, sharedParams));
    }

    public static String reconstructFence(FencedCodeBlock fcb) {
        String indent = " ".repeat(fcb.getFenceIndent());
        int fenceLen = fcb.getOpeningFenceLength() != null ? fcb.getOpeningFenceLength() : 3;
        String fenceMarker = fcb.getFenceCharacter().repeat(fenceLen);
        String info = fcb.getInfo() != null ? fcb.getInfo() : "";
        return indent + fenceMarker + info + "\n" + fcb.getLiteral() + indent + fenceMarker + "\n";
    }
}
