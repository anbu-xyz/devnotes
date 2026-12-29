package uk.anbu.devnotes.markdown.code.datablock;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.core.JsonProcessingException;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Slf4j
@Data
public class YamlCodeblockConfig {
    // for the data page API; left out of the checksum, so adding them keeps a block's id
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String name;
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    private String description;
    private String source;
    private String query;
    private String header;

    @JsonProperty("hide-row-count")
    private boolean hideRowCount = false;
    @JsonProperty("columns-to-exclude")
    @JsonSetter(nulls = Nulls.SKIP)
    private List<String> columnsToExclude = List.of();
    @JsonProperty("combine-single-column")
    private boolean combineSingleColumn = true;
    @JsonProperty("hide-row-count-when-less-than")
    private int hideRowCountWhenLessThan = 10;
    @JsonProperty("transpose")
    private boolean transpose = false;

    private SqlOptions options;
    private Map<String, SqlParameter> parameters = Map.of();

    @JsonProperty("column-formats")
    private Map<String, ColumnFormatConfig> columnFormats = Map.of();


    @Data
    public static class SqlOptions {
        @JsonProperty("row-limit")
        private int rowLimit = 100;
        private List<String> columns;
    }

    @Data
    public static class SqlParameter {
        private Object value;
        // optional type: integer, long, double, boolean, string, date, timestamp, blob, etc.
        private String type;

        @JsonCreator
        public SqlParameter(Object raw) {
            if (raw == null) return;
            if (raw instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) raw;
                this.value = m.get("value");
                Object t = m.get("type");
                this.type = t == null ? null : t.toString();
            } else {
                // scalar shorthand
                this.value = raw;
            }
        }

        // default constructor for Jackson when provided an object with properties
        public SqlParameter() {}
    }

    @Data
    public static class ColumnFormatConfig {
        /**
         * A {@link java.text.DecimalFormat} pattern used to format numeric column values,
         * e.g. {@code "#,##0.00"} or {@code "#,##0.0000"}.
         */
        @JsonProperty("number-format")
        private String numberFormat;

        // left out of the checksum when unset, so blocks without them keep their ids
        /** Replaces the cell text; {@code {column}} stands for a value of the row. */
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        private String template;
        /** Makes the cell a link to this address, with placeholders as in {@code template}. */
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        private String link;
        /** {@code json-pretty} shows JSON indented. */
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        private String format;
    }

    public String checksum() {
        return checksum(Map.of());
    }

    /**
     * Compute a deterministic SHA-256 checksum of this config's full contents.
     * The object is serialized to JSON with stable ordering and inclusion settings
     * to ensure the same inputs always produce the same checksum.
     * The returned value is a lowercase hex string safe for use as a filename.
     */
    public String checksum(Map<String, Object> sharedParams) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            // deterministic property ordering
            mapper.configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true);
            mapper.configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
            // include nulls/empties so presence/absence is deterministic
            mapper.setSerializationInclusion(JsonInclude.Include.ALWAYS);
            // stable date/time formatting if any java.time types are present
            mapper.registerModule(new JavaTimeModule());
            mapper.configure(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS, false);

            byte[] bytes = mapper.writeValueAsBytes(this);
            byte[] sharedBytes = mapper.writeValueAsBytes(sharedParams);
            
            // Log inputs for debugging
            String configJson = mapper.writeValueAsString(this);
            String sharedParamsJson = mapper.writeValueAsString(sharedParams);
            log.debug("Computing block ID checksum:");
            log.debug("  Config JSON: {}", configJson);
            log.debug("  Shared params JSON: {}", sharedParamsJson);
            log.debug("  Config bytes length: {}", bytes.length);
            log.debug("  Shared params bytes length: {}", sharedBytes.length);
            
            // combine both byte arrays for checksum
            byte[] combined = new byte[bytes.length + sharedBytes.length];
            System.arraycopy(bytes, 0, combined, 0, bytes.length);
            System.arraycopy(sharedBytes, 0, combined, bytes.length, sharedBytes.length);

            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(combined);
            String checksum = bytesToHex(digest);
            
            log.debug("  Computed checksum: {}", checksum);
            
            return checksum;
        } catch (JsonProcessingException | NoSuchAlgorithmException e) {
            log.error("Failed to compute checksum", e);
            throw new IllegalStateException("Failed to compute checksum", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit((b & 0xF), 16));
        }
        return sb.toString();
    }
}
