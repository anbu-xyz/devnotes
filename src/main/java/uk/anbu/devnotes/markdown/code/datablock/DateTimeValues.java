package uk.anbu.devnotes.markdown.code.datablock;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;

/**
 * Reads query values, turning date-and-time ones into the text data blocks show. Drivers differ in what they
 * return for these, and some of Oracle's types can only be read while the connection is open.
 */
public final class DateTimeValues {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd");

    // a fraction of a second is written only when there is one, without trailing zeros
    private static final DateTimeFormatter DATE_TIME = new DateTimeFormatterBuilder()
            .appendPattern("uuuu-MM-dd HH:mm:ss")
            .appendFraction(ChronoField.NANO_OF_SECOND, 0, 9, true)
            .toFormatter();

    private static final DateTimeFormatter OFFSET = DateTimeFormatter.ofPattern("xxx");

    private DateTimeValues() {
    }

    /** The column's value in the current row: text for a date and time, otherwise what the driver returns. */
    public static Object read(ResultSet rs, int column) throws SQLException {
        var value = rs.getObject(column);
        if (value == null) {
            return null;
        }
        return switch (value.getClass().getName()) {
            case "oracle.sql.TIMESTAMPTZ" -> zoned(rs.getObject(column, ZonedDateTime.class));
            case "oracle.sql.TIMESTAMPLTZ" -> local(rs.getObject(column, LocalDateTime.class));
            default -> switch (value) {
                case Timestamp timestamp -> local(asStored(rs, column, timestamp));
                case LocalDateTime dateTime -> local(dateTime);
                case OffsetDateTime dateTime -> zoned(dateTime.toZonedDateTime());
                case ZonedDateTime dateTime -> zoned(dateTime);
                default -> value;
            };
        };
    }

    /**
     * The date and time as the database holds it. A {@link Timestamp} is an instant in this machine's zone, so a
     * time its clocks skip for daylight saving would move by an hour.
     */
    private static LocalDateTime asStored(ResultSet rs, int column, Timestamp timestamp) {
        try {
            var dateTime = rs.getObject(column, LocalDateTime.class);
            return dateTime == null ? timestamp.toLocalDateTime() : dateTime;
        } catch (SQLException e) {
            // some drivers refuse this for columns that have a time zone
            return timestamp.toLocalDateTime();
        }
    }

    private static String local(LocalDateTime dateTime) {
        return dateTime.toLocalTime().equals(LocalTime.MIDNIGHT) ? DATE.format(dateTime) : DATE_TIME.format(dateTime);
    }

    private static String zoned(ZonedDateTime dateTime) {
        TemporalAccessor value = dateTime;
        var zone = dateTime.getZone() instanceof ZoneOffset ? OFFSET.format(value) : dateTime.getZone().getId();
        return DATE_TIME.format(value) + " " + zone;
    }
}
