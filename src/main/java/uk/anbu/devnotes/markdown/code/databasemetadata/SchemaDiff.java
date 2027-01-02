package uk.anbu.devnotes.markdown.code.databasemetadata;

import uk.anbu.devnotes.markdown.code.databasemetadata.DatabaseMetadataConfig.ColumnConfig;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Compares a documented table with the live one, and brings the documented one up to date without
 * losing what people wrote: descriptions, values and custom Java types. Constraint and index names
 * are ignored, as they often differ between environments.
 */
public final class SchemaDiff {

    private SchemaDiff() {
    }

    /** @param column null for a change to the table's keys or indexes */
    public record Change(String column, String field, String page, String database) {
    }

    public record TableDiff(String table, List<String> addedColumns, List<String> removedColumns,
                            List<Change> changes) {
        public boolean isEmpty() {
            return addedColumns.isEmpty() && removedColumns.isEmpty() && changes.isEmpty();
        }
    }

    public static TableDiff compare(DatabaseMetadataConfig page, DatabaseMetadataConfig live) {
        var documented = byLowerName(page.getColumns());
        var actual = byLowerName(live.getColumns());
        var added = actual.keySet().stream().filter(c -> !documented.containsKey(c)).toList();
        var removed = documented.keySet().stream().filter(c -> !actual.containsKey(c)).toList();
        var changes = new ArrayList<Change>();
        actual.forEach((name, column) -> {
            var old = documented.get(name);
            if (old == null) {
                return;
            }
            // a type the page does not have yet, from another database product, is not a change
            changedType(changes, name, "h2-type", old.getH2Type(), column.getH2Type());
            changedType(changes, name, "oracle-type", old.getOracleType(), column.getOracleType());
            changedType(changes, name, "db-type", old.getDbType(), column.getDbType());
            changed(changes, name, "nullable", String.valueOf(!Boolean.FALSE.equals(old.getNullable())),
                    String.valueOf(!Boolean.FALSE.equals(column.getNullable())));
            changed(changes, name, "default", old.getDefaultValue(), column.getDefaultValue());
        });
        changed(changes, null, "type", page.getTable().getType(), live.getTable().getType());
        changed(changes, null, "primary-key", text(page.getPrimaryKey(), Function.identity()),
                text(live.getPrimaryKey(), Function.identity()));
        changed(changes, null, "foreign-keys", text(page.getForeignKeys(), SchemaDiff::describe),
                text(live.getForeignKeys(), SchemaDiff::describe));
        changed(changes, null, "indexes", text(page.getIndexes(), SchemaDiff::describe),
                text(live.getIndexes(), SchemaDiff::describe));
        return new TableDiff(page.getTable().getName(), added, removed, changes);
    }

    /** The live structure, with the page's descriptions, values, source and other database types. */
    public static DatabaseMetadataConfig merge(DatabaseMetadataConfig page, DatabaseMetadataConfig live) {
        var table = new DatabaseMetadataConfig.TableInfo();
        table.setName(page.getTable().getName());
        table.setDescription(firstNonNull(page.getTable().getDescription(), live.getTable().getDescription()));
        table.setDatasource(firstNonNull(page.getTable().getDatasource(), live.getTable().getDatasource()));
        table.setSchema(firstNonNull(page.getTable().getSchema(), live.getTable().getSchema()));
        table.setType(live.getTable().getType());

        var documented = byLowerName(page.getColumns());
        var columns = new LinkedHashMap<String, ColumnConfig>();
        live.getColumns().forEach((name, column) -> {
            var old = documented.get(name.toLowerCase(Locale.ROOT));
            columns.put(name, old == null ? column : merge(old, column));
        });

        var merged = new DatabaseMetadataConfig();
        merged.setTable(table);
        merged.setColumns(columns);
        merged.setPrimaryKey(live.getPrimaryKey());
        merged.setForeignKeys(live.getForeignKeys());
        merged.setIndexes(live.getIndexes());
        return merged;
    }

    private static ColumnConfig merge(ColumnConfig old, ColumnConfig live) {
        var changes = new ArrayList<Change>();
        changedType(changes, "", "h2-type", old.getH2Type(), live.getH2Type());
        changedType(changes, "", "oracle-type", old.getOracleType(), live.getOracleType());
        changedType(changes, "", "db-type", old.getDbType(), live.getDbType());

        var column = new ColumnConfig();
        column.setH2Type(firstNonNull(live.getH2Type(), old.getH2Type()));
        column.setOracleType(firstNonNull(live.getOracleType(), old.getOracleType()));
        column.setDbType(firstNonNull(live.getDbType(), old.getDbType()));
        column.setJavaType(changes.isEmpty() ? firstNonNull(old.getJavaType(), live.getJavaType())
                : live.getJavaType());
        column.setNullable(live.getNullable());
        column.setDefaultValue(live.getDefaultValue());
        column.setDescription(firstNonNull(old.getDescription(), live.getDescription()));
        column.setValues(old.getValues());
        return column;
    }

    private static void changedType(List<Change> changes, String column, String field, String page, String live) {
        if (page != null && live != null && !sameType(page, live)) {
            changes.add(new Change(column, field, page, live));
        }
    }

    // standard spellings of one type; databases report the long one, people tend to write the short one
    private static final Map<String, String> ALIASES = Map.of(
            "varchar", "charactervarying",
            "char", "character",
            "int", "integer",
            "decimal", "numeric",
            "bool", "boolean",
            "double", "doubleprecision",
            "clob", "characterlargeobject",
            "blob", "binarylargeobject");

    /** Whether the live type is the documented one. A documented type without a size allows any size. */
    private static boolean sameType(String page, String live) {
        var documented = normalised(page);
        var actual = normalised(live);
        return documented.equals(actual) || !documented.contains("(") && documented.equals(withoutSize(actual));
    }

    private static String normalised(String type) {
        var compact = type.replaceAll("\\s", "").toLowerCase(Locale.ROOT);
        var base = withoutSize(compact);
        var alias = ALIASES.get(base);
        return alias == null ? compact : alias + compact.substring(base.length());
    }

    private static String withoutSize(String type) {
        var size = type.indexOf('(');
        return size < 0 ? type : type.substring(0, size);
    }

    private static void changed(List<Change> changes, String column, String field, String page, String live) {
        if (!Objects.equals(page, live)) {
            changes.add(new Change(column, field, page, live));
        }
    }

    private static <T> String text(List<T> items, Function<T, String> describe) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        return String.join("; ", items.stream().map(describe).map(s -> s.toLowerCase(Locale.ROOT))
                .sorted().toList());
    }

    public static String describe(DatabaseMetadataConfig.ForeignKey key) {
        var reference = key.getReferences();
        if (reference == null) {
            return String.join(", ", key.getColumns());
        }
        var schema = reference.getSchema() == null ? "" : reference.getSchema() + ".";
        return String.join(", ", key.getColumns()) + " -> " + schema + reference.getTable()
                + "(" + String.join(", ", reference.getColumns()) + ")";
    }

    public static String describe(DatabaseMetadataConfig.Index index) {
        return (Boolean.TRUE.equals(index.getUnique()) ? "unique " : "") + "(" + String.join(", ", index.getColumns())
                + ")";
    }

    private static Map<String, ColumnConfig> byLowerName(Map<String, ColumnConfig> columns) {
        var result = new LinkedHashMap<String, ColumnConfig>();
        if (columns != null) {
            columns.forEach((name, column) -> result.put(name.toLowerCase(Locale.ROOT),
                    column == null ? new ColumnConfig() : column));
        }
        return result;
    }

    private static <T> T firstNonNull(T first, T second) {
        return first != null ? first : second;
    }
}
