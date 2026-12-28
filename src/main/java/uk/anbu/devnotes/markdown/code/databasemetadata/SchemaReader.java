package uk.anbu.devnotes.markdown.code.databasemetadata;

import uk.anbu.devnotes.util.JdbcTypeMapper;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads tables and views from JDBC metadata; no table rows are read. Schema names match exactly. For
 * databases without schemas, such as MySQL, a "schema" is a catalog.
 */
public final class SchemaReader {

    private static final Set<String> SYSTEM_SCHEMAS =
            Set.of("information_schema", "pg_catalog", "sys", "system", "mysql", "performance_schema");

    private SchemaReader() {
    }

    private record Found(String schema, String name, boolean view, String remarks) {
    }

    public static List<String> schemas(Connection connection) throws SQLException {
        var meta = connection.getMetaData();
        var catalogs = !meta.supportsSchemasInTableDefinitions();
        var names = new TreeSet<String>();
        try (var rs = catalogs ? meta.getCatalogs() : meta.getSchemas()) {
            while (rs.next()) {
                names.add(rs.getString(catalogs ? "TABLE_CAT" : "TABLE_SCHEM"));
            }
        }
        return List.copyOf(names);
    }

    /**
     * The tables and views, sorted by name.
     *
     * @param schema       exact schema name, or null for every schema but the system ones
     * @param tablePattern a JDBC pattern such as {@code ORD%}, or null for all
     * @param datasource   recorded in each table
     */
    public static List<DatabaseMetadataConfig> read(Connection connection, String datasource, String schema,
                                                    String tablePattern) throws SQLException {
        var meta = connection.getMetaData();
        var found = find(meta, schema, tablePattern == null || tablePattern.isBlank() ? "%" : tablePattern);
        var tables = new ArrayList<DatabaseMetadataConfig>();
        for (var table : found) {
            tables.add(describe(meta, datasource, table));
        }
        return tables;
    }

    /** The first table or view of that name, ignoring case. */
    public static java.util.Optional<DatabaseMetadataConfig> table(Connection connection, String datasource,
                                                                   String schema, String name)
            throws SQLException {
        var meta = connection.getMetaData();
        for (var table : find(meta, schema, "%")) {
            if (table.name().equalsIgnoreCase(name)) {
                return java.util.Optional.of(describe(meta, datasource, table));
            }
        }
        return java.util.Optional.empty();
    }

    private static List<Found> find(DatabaseMetaData meta, String schema, String tablePattern) throws SQLException {
        var catalogs = !meta.supportsSchemasInTableDefinitions();
        var exact = schema == null || schema.isBlank() ? null : schema;
        var found = new ArrayList<Found>();
        try (var rs = meta.getTables(catalogs ? exact : null, catalogs ? null : escape(meta, exact), tablePattern,
                new String[]{"TABLE", "VIEW"})) {
            while (rs.next()) {
                var namespace = rs.getString(catalogs ? "TABLE_CAT" : "TABLE_SCHEM");
                var wanted = exact != null ? exact.equals(namespace)
                        : namespace == null || !SYSTEM_SCHEMAS.contains(namespace.toLowerCase(Locale.ROOT));
                if (wanted) {
                    var type = rs.getString("TABLE_TYPE");
                    found.add(new Found(namespace, rs.getString("TABLE_NAME"),
                            type != null && type.toUpperCase(Locale.ROOT).contains("VIEW"),
                            rs.getString("REMARKS")));
                }
            }
        }
        found.sort(Comparator.comparing((Found f) -> f.name().toLowerCase(Locale.ROOT))
                .thenComparing(f -> String.valueOf(f.schema())));
        return found;
    }

    private static String escape(DatabaseMetaData meta, String name) throws SQLException {
        var escape = meta.getSearchStringEscape();
        if (name == null || escape == null || escape.isEmpty()) {
            return name;
        }
        return name.replace(escape, escape + escape).replace("_", escape + "_").replace("%", escape + "%");
    }

    private static DatabaseMetadataConfig describe(DatabaseMetaData meta, String datasource, Found found)
            throws SQLException {
        var table = new DatabaseMetadataConfig.TableInfo();
        table.setName(lower(found.name()));
        table.setDescription(blankToNull(found.remarks()));
        table.setDatasource(datasource);
        table.setSchema(found.schema());
        table.setType(found.view() ? "view" : null);

        var config = new DatabaseMetadataConfig();
        config.setTable(table);
        var catalogs = !meta.supportsSchemasInTableDefinitions();
        var catalog = catalogs ? found.schema() : null;
        var schema = catalogs ? null : found.schema();
        readColumns(meta, catalog, schema, found, config);
        if (!found.view()) {
            readPrimaryKey(meta, catalog, schema, found.name(), config);
            readForeignKeys(meta, catalog, schema, found, config);
            readIndexes(meta, catalog, schema, found.name(), config);
        }
        return config;
    }

    private static void readColumns(DatabaseMetaData meta, String catalog, String schema, Found found,
                                    DatabaseMetadataConfig config) throws SQLException {
        var product = meta.getDatabaseProductName();
        var typeField = JdbcTypeMapper.resolveTypeFieldName(product);
        try (var rs = meta.getColumns(catalog, escape(meta, schema), escape(meta, found.name()), "%")) {
            while (rs.next()) {
                // read in column order: some drivers cannot go back past the default
                var name = rs.getString("COLUMN_NAME");
                var typeName = rs.getString("TYPE_NAME");
                var type = JdbcTypeMapper.formatType(product, typeName, rs.getInt("COLUMN_SIZE"),
                        rs.getInt("DECIMAL_DIGITS"));
                var nullable = rs.getInt("NULLABLE");
                var remarks = rs.getString("REMARKS");
                var defaultValue = rs.getString("COLUMN_DEF");

                var column = new DatabaseMetadataConfig.ColumnConfig();
                switch (typeField) {
                    case "h2-type" -> column.setH2Type(type);
                    case "oracle-type" -> column.setOracleType(type);
                    default -> column.setDbType(type);
                }
                column.setJavaType(JdbcTypeMapper.toJavaType(typeName));
                column.setNullable(nullable == DatabaseMetaData.columnNoNulls ? Boolean.FALSE : null);
                column.setDefaultValue(unqualified(defaultValue, found.schema()));
                column.setDescription(blankToNull(remarks));
                config.getColumns().put(lower(name), column);
            }
        }
    }

    /** Takes the schema out of a default such as a sequence, so that environments compare equal. */
    private static String unqualified(String defaultValue, String schema) {
        var value = blankToNull(defaultValue);
        if (value == null || schema == null) {
            return value;
        }
        return value.strip().replaceAll("(?i)\"?" + Pattern.quote(Matcher.quoteReplacement(schema)) + "\"?\\.", "");
    }

    private static void readPrimaryKey(DatabaseMetaData meta, String catalog, String schema, String table,
                                       DatabaseMetadataConfig config) throws SQLException {
        var columns = new TreeMap<Integer, String>();
        try (var rs = meta.getPrimaryKeys(catalog, schema, table)) {
            while (rs.next()) {
                columns.put(rs.getInt("KEY_SEQ"), lower(rs.getString("COLUMN_NAME")));
            }
        }
        config.setPrimaryKey(new ArrayList<>(columns.values()));
    }

    private static void readForeignKeys(DatabaseMetaData meta, String catalog, String schema, Found found,
                                        DatabaseMetadataConfig config) throws SQLException {
        var keys = new TreeMap<String, DatabaseMetadataConfig.ForeignKey>();
        try (var rs = meta.getImportedKeys(catalog, schema, found.name())) {
            while (rs.next()) {
                var referencedSchema = rs.getString(catalog == null ? "PKTABLE_SCHEM" : "PKTABLE_CAT");
                var referencedTable = lower(rs.getString("PKTABLE_NAME"));
                var name = rs.getString("FK_NAME");
                var key = keys.computeIfAbsent(name == null ? referencedTable : name, k -> {
                    var reference = new DatabaseMetadataConfig.Reference();
                    reference.setTable(referencedTable);
                    reference.setSchema(referencedSchema == null || referencedSchema.equals(found.schema())
                            ? null : referencedSchema);
                    var foreignKey = new DatabaseMetadataConfig.ForeignKey();
                    foreignKey.setName(name);
                    foreignKey.setReferences(reference);
                    return foreignKey;
                });
                key.getColumns().add(lower(rs.getString("FKCOLUMN_NAME")));
                key.getReferences().getColumns().add(lower(rs.getString("PKCOLUMN_NAME")));
            }
        }
        config.setForeignKeys(keys.values().stream()
                .sorted(Comparator.comparing(k -> k.getColumns().toString()))
                .collect(java.util.stream.Collectors.toList()));
    }

    private static void readIndexes(DatabaseMetaData meta, String catalog, String schema, String table,
                                    DatabaseMetadataConfig config) throws SQLException {
        Map<String, DatabaseMetadataConfig.Index> indexes = new TreeMap<>();
        Map<String, Map<Integer, String>> columns = new TreeMap<>();
        try (ResultSet rs = meta.getIndexInfo(catalog, schema, table, false, true)) {
            while (rs.next()) {
                var name = rs.getString("INDEX_NAME");
                var column = rs.getString("COLUMN_NAME");
                if (rs.getShort("TYPE") == DatabaseMetaData.tableIndexStatistic || name == null || column == null) {
                    continue;
                }
                var unique = !rs.getBoolean("NON_UNIQUE");
                indexes.computeIfAbsent(name, k -> {
                    var index = new DatabaseMetadataConfig.Index();
                    index.setName(name);
                    index.setUnique(unique ? Boolean.TRUE : null);
                    return index;
                });
                columns.computeIfAbsent(name, k -> new TreeMap<>())
                        .put(rs.getInt("ORDINAL_POSITION"), lower(column));
            }
        }
        indexes.forEach((name, index) -> index.setColumns(new ArrayList<>(columns.get(name).values())));
        config.setIndexes(indexes.values().stream()
                // the primary key's own index says nothing new
                .filter(index -> !(Boolean.TRUE.equals(index.getUnique())
                        && index.getColumns().equals(config.getPrimaryKey())))
                .sorted(Comparator.comparing(i -> i.getColumns().toString()))
                .collect(java.util.stream.Collectors.toList()));
    }

    private static String lower(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() || value.strip().equalsIgnoreCase("NULL") ? null : value.strip();
    }
}
