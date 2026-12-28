package uk.anbu.devnotes.markdown.code.databasemetadata;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DatabaseMetadataConfig {

    private TableInfo table;
    private Map<String, ColumnConfig> columns = new LinkedHashMap<>();

    @JsonProperty("primary-key")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<String> primaryKey = new ArrayList<>();

    @JsonProperty("foreign-keys")
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<ForeignKey> foreignKeys = new ArrayList<>();

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private List<Index> indexes = new ArrayList<>();

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class TableInfo {
        private String name;
        private String description;
        private String datasource;
        /** The schema in that datasource. */
        private String schema;
        /** "view" for a view, otherwise absent. */
        private String type;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ColumnConfig {
        @JsonProperty("oracle-type")
        private String oracleType;

        @JsonProperty("h2-type")
        private String h2Type;

        @JsonProperty("db-type")
        private String dbType;

        @JsonProperty("java-type")
        private String javaType;

        /** {@code false} for NOT NULL, otherwise absent. */
        private Boolean nullable;

        @JsonProperty("default")
        private String defaultValue;

        private String description;

        /** Allowed values and their meanings, e.g. { "PRP": "Perpetual bond" } */
        private Map<String, String> values;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class ForeignKey {
        private String name;
        private List<String> columns = new ArrayList<>();
        private Reference references;
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Reference {
        /** Absent when the table is in the same schema. */
        private String schema;
        private String table;
        private List<String> columns = new ArrayList<>();
    }

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class Index {
        private String name;
        private List<String> columns = new ArrayList<>();
        private Boolean unique;
    }
}
