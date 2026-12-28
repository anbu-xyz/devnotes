package uk.anbu.devnotes.markdown.code.datablock;

import org.springframework.jdbc.core.namedparam.EmptySqlParameterSource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The values bound to the {@code :name} parameters of a data block's query. */
public final class QueryParameters {

    /** Added to the shared parameters to make block ids change with the rates; not a query value. */
    public static final String EXCHANGE_RATES_VERSION = "__exchangeRatesVersion";

    private QueryParameters() {
    }

    /** The names the query uses, in order of first use. */
    public static Set<String> names(String query) {
        var parsed = NamedParameterUtils.parseSqlStatement(query);
        var names = new LinkedHashSet<String>();
        NamedParameterUtils.buildSqlParameterList(parsed, EmptySqlParameterSource.INSTANCE)
                .forEach(parameter -> names.add(parameter.getName()));
        return names;
    }

    /** The block's own values, overridden by the shared ones. */
    public static Map<String, Object> values(YamlCodeblockConfig config, Map<String, Object> sharedParams) {
        var values = new LinkedHashMap<String, Object>();
        if (config.getParameters() != null) {
            config.getParameters().forEach((name, parameter) -> {
                if (parameter != null) {
                    values.put(name, parameter.getValue());
                }
            });
        }
        values.putAll(sharedParams);
        values.remove(EXCHANGE_RATES_VERSION);
        return values;
    }

    /** The type the block declares for a name, or null. */
    public static String declaredType(YamlCodeblockConfig config, String name) {
        var parameter = config.getParameters() == null ? null : config.getParameters().get(name);
        return parameter == null ? null : parameter.getType();
    }

    /** A declared type applies to every value of that name, wherever the value comes from. */
    public static MapSqlParameterSource source(YamlCodeblockConfig config, Map<String, Object> sharedParams) {
        var source = new MapSqlParameterSource();
        values(config, sharedParams).forEach((name, value) -> {
            var type = declaredType(config, name);
            Object bound;
            try {
                bound = coerce(value, type);
            } catch (IllegalArgumentException e) {
                // left as written, for the database to accept or refuse
                bound = value == null ? null : value.toString();
            }
            var sqlType = sqlType(type);
            if (sqlType == Types.OTHER) {
                source.addValue(name, bound);
            } else {
                source.addValue(name, bound, sqlType);
            }
        });
        return source;
    }

    /**
     * Converts a value, or each item of a list, to the declared type.
     *
     * @throws IllegalArgumentException when the value does not fit the type
     */
    public static Object coerce(Object value, String type) {
        if (value == null || type == null || type.isBlank()) {
            return value;
        }
        if (value instanceof List<?> list) {
            var items = new ArrayList<>();
            list.forEach(item -> items.add(coerce(item, type)));
            return items;
        }
        var text = value.toString();
        try {
            return switch (type.trim().toLowerCase(Locale.ROOT)) {
                case "int", "integer", "short", "tinyint" -> new BigDecimal(text).intValueExact();
                case "long", "bigint" -> new BigDecimal(text).longValueExact();
                case "double", "float", "real" -> Double.parseDouble(text);
                case "bigdecimal", "decimal" -> new BigDecimal(text);
                case "boolean", "bool" -> {
                    if (!text.equalsIgnoreCase("true") && !text.equalsIgnoreCase("false")) {
                        throw new IllegalArgumentException("Not true or false: " + text);
                    }
                    yield Boolean.parseBoolean(text);
                }
                case "string", "varchar", "text" -> text;
                case "date" -> Date.valueOf(LocalDate.parse(text));
                case "timestamp", "datetime" -> Timestamp.valueOf(
                        text.length() == 10 ? LocalDate.parse(text).atStartOfDay() : LocalDateTime.parse(text));
                default -> value;
            };
        } catch (ArithmeticException | DateTimeParseException | NumberFormatException e) {
            throw new IllegalArgumentException("Not a valid " + type + ": " + text, e);
        }
    }

    private static int sqlType(String type) {
        if (type == null || type.isBlank()) {
            return Types.OTHER;
        }
        return switch (type.trim().toLowerCase(Locale.ROOT)) {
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
}
