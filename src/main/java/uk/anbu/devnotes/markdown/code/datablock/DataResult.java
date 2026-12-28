package uk.anbu.devnotes.markdown.code.datablock;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The rows a query returned, in a form that survives being written as JSON. Each column records
 * what kind of value it holds, so that the rows read back display as the originals did.
 *
 * @param fetchedAt when the query ran, as an ISO-8601 instant
 */
public record DataResult(List<Column> columns, List<List<Object>> rows, boolean truncated, String fetchedAt) {

    public record Column(String name, String type) {
    }

    /** Stands in for a blob, of which only the size is shown. */
    public record BlobSize(long length) {
        @Override
        public String toString() {
            return "<blob, " + length + " bytes>";
        }
    }

    /**
     * @param described the query's columns by name, each with the type the database declares, so that a
     *                  result without rows still has its columns
     */
    public static DataResult of(Map<String, String> described, List<? extends Map<String, Object>> queried,
                                boolean truncated) {
        var columns = described.entrySet().stream()
                .map(column -> new Column(column.getKey(), type(queried, column.getKey(), column.getValue())))
                .toList();
        var rows = new ArrayList<List<Object>>();
        for (var row : queried) {
            var values = new ArrayList<>();
            columns.forEach(column -> values.add(encode(row.get(column.name()), column.type())));
            rows.add(values);
        }
        return new DataResult(columns, rows, truncated, Instant.now().toString());
    }

    /** The type name for a {@link java.sql.Types} value. */
    public static String typeOfSql(int sqlType) {
        return switch (sqlType) {
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT -> "integer";
            case Types.DECIMAL, Types.NUMERIC -> "decimal";
            case Types.FLOAT, Types.DOUBLE -> "double";
            case Types.REAL -> "float";
            case Types.BOOLEAN, Types.BIT -> "boolean";
            case Types.BLOB -> "blob";
            default -> "string";
        };
    }

    /** The rows as new maps of column name to value, which the caller may change. */
    public List<LinkedHashMap<String, Object>> toRows() {
        var result = new ArrayList<LinkedHashMap<String, Object>>();
        for (var values : rows) {
            var row = new LinkedHashMap<String, Object>();
            for (int i = 0; i < columns.size(); i++) {
                row.put(columns.get(i).name(), decode(values.get(i), columns.get(i).type()));
            }
            result.add(row);
        }
        return result;
    }

    private static String type(List<? extends Map<String, Object>> rows, String column, String declared) {
        var types = rows.stream().map(row -> row.get(column)).filter(value -> value != null)
                .map(DataResult::typeOf).distinct().toList();
        return switch (types.size()) {
            case 0 -> declared;
            case 1 -> types.getFirst();
            default -> "string";
        };
    }

    private static String typeOf(Object value) {
        return switch (value) {
            case Integer i -> "integer";
            case Long l -> "integer";
            case Short s -> "integer";
            case Byte b -> "integer";
            case BigInteger b -> "integer";
            case BigDecimal d -> "decimal";
            case Double d -> "double";
            case Float f -> "float";
            case Boolean b -> "boolean";
            case BlobSize b -> "blob";
            case Blob b -> "blob";
            default -> "string";
        };
    }

    private static Object encode(Object value, String type) {
        if (value == null) {
            return null;
        }
        return switch (type) {
            // text keeps every digit and the scale
            case "integer", "decimal", "double", "float" -> value.toString();
            case "boolean" -> value;
            case "blob" -> value instanceof BlobSize size ? size.length() : blobLength((Blob) value);
            default -> value instanceof Clob clob ? text(clob) : value.toString();
        };
    }

    private static Object decode(Object value, String type) {
        if (value == null) {
            return null;
        }
        return switch (type) {
            case "integer" -> new BigInteger(value.toString());
            case "decimal" -> new BigDecimal(value.toString());
            case "double" -> Double.valueOf(value.toString());
            case "float" -> Float.valueOf(value.toString());
            case "blob" -> new BlobSize(((Number) value).longValue());
            default -> value;
        };
    }

    private static long blobLength(Blob blob) {
        try {
            return blob.length();
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read a blob", e);
        }
    }

    private static String text(Clob clob) {
        try {
            return clob.getSubString(1, (int) Math.min(clob.length(), Integer.MAX_VALUE));
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot read a clob", e);
        }
    }
}
