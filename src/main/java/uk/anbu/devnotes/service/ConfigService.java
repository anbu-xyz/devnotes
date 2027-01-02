package uk.anbu.devnotes.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Optional;

public interface ConfigService {
    DataSourceConfig getDataSourceConfig(String name);

    Optional<String> getSshKey();

    Optional<String> getChromeDriverLocation();

    String getDocsDirectory();

    String getSshKeyFile();

    int getSqlMaxRows();

    java.util.Map<String, ConfigServiceImpl.DataSourceConfig> getDataSources();

    /** Returns {@code true} when an encryption passphrase has been activated in memory. */
    boolean isEncryptionKeySet();

    /**
     * Re-reads datasource passwords from disk (decrypting any {@code ENC(...)} tokens with
     * the current key), then writes them back encrypted.  Call this immediately after a new
     * passphrase has been accepted so that any previously plain-text passwords are encrypted.
     */
    void reEncryptAndSave();

    /**
     * Reads the datasource passwords with the current key, switches keys using
     * {@code activateNewKey}, then writes them back encrypted with the new one.
     */
    void changeEncryptionKey(Runnable activateNewKey);

    @JsonIgnoreProperties(ignoreUnknown = true)
    /**
     * @param type   groups datasources that hold the same tables, such as the dev and UAT copies of one database
     * @param schema the schema of those tables in this datasource, as their names may differ between environments
     */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    record DataSourceConfig(String name, String url, String username, String password, Boolean readOnly,
                            String type, String schema) {
        /** A datasource is read only unless it says otherwise. */
        public DataSourceConfig {
            readOnly = readOnly == null || readOnly;
            type = type == null || type.isBlank() ? null : type.strip();
            schema = schema == null || schema.isBlank() ? null : schema.strip();
        }

        public DataSourceConfig(String name, String url, String username, String password, Boolean readOnly) {
            this(name, url, username, password, readOnly, null, null);
        }

        public DataSourceConfig(String name, String url, String username, String password) {
            this(name, url, username, password, true);
        }

        public DataSourceConfig withUrl(String newUrl) {
            return new DataSourceConfig(name, newUrl, username, password, readOnly, type, schema);
        }

        public DataSourceConfig withUsername(String newUsername) {
            return new DataSourceConfig(name, url, newUsername, password, readOnly, type, schema);
        }

        public DataSourceConfig withPassword(String newPassword) {
            return new DataSourceConfig(name, url, username, newPassword, readOnly, type, schema);
        }

        public DataSourceConfig withReadOnly(boolean newReadOnly) {
            return new DataSourceConfig(name, url, username, password, newReadOnly, type, schema);
        }

        public DataSourceConfig withType(String newType) {
            return new DataSourceConfig(name, url, username, password, readOnly, newType, schema);
        }

        public DataSourceConfig withSchema(String newSchema) {
            return new DataSourceConfig(name, url, username, password, readOnly, type, newSchema);
        }
    }

    record OtherConfigs(int sqlMaxRows, String chromeDriverLocation) {
    }
}
