package uk.anbu.devnotes.scripting;

import lombok.Value;

/** What a script may know about a datasource. The password is left out. */
@Value
public class DatasourceInfo {
    String name;
    String url;
    String username;
    boolean readOnly;
}
