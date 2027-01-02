# Database Metadata

## Database Metadata Blocks (`DatabaseMetadataBlockTranslator`)

Database metadata blocks use a YAML mini-language inside a `` ```database-metadata `` fence to
document a single DB table inline in a wiki page:

```yaml
table:
  name: instrument
  description: Store instruments used in trading.
  datasource: myDatasource      # optional - enables the "Check against DB" button
columns:
  name:
    oracle-type: varchar2(200)
    h2-type: varchar(200)
    java-type: java.lang.String
    description: Instrument name
  type:
    oracle-type: varchar2(20)
    h2-type: varchar(20)
    java-type: java.lang.String
    description: Instrument type
    values:
      PRP: Perpetual bond
      EQU: Equity
  # db-type is used for databases other than H2 / Oracle (e.g. PostgreSQL, MySQL)
  last_updated:
    db-type: timestamptz
    java-type: java.sql.Timestamp
    description: Last update time
```

The three type fields (`oracle-type`, `h2-type`, `db-type`) are mutually exclusive - only the one
matching the live DB is populated; the others are omitted (Jackson `@JsonInclude(NON_NULL)`).

**Rendering** (`DatabaseMetadataBlockTranslator`): Parses the YAML into a `DatabaseMetadataConfig`
POJO and builds a j2html card (title bar + `<table class="db-meta-table">`). The rendered columns
table has seven columns: **Column / Oracle Type / H2 Type / DB Type / Java Type / Description /
Values**. When `table.datasource` is present, an HTMX `<form>` with a "Check against DB ▶"
button is appended.

**Diff endpoint** (`DatabaseMetadataController`, `POST /database-metadata/check`): Accepts
`datasource` + `yamlContent` form params. Reads the live table with `SchemaReader`, in the block's
`table.schema` when it has one, then computes three sets:

| Set | Meaning |
|---|---|
| **Matched** | Columns in both the wiki and the live DB |
| **Undocumented** | Live DB columns absent from the wiki |
| **Ghost** | Wiki columns absent from the live DB |

The response is rendered by `database-metadata-diff.jte` and swapped into the target `<div>` via
HTMX `hx-swap="innerHTML"`.

**Key files:**

| File | Role |
|---|---|
| `markdown/code/databasemetadata/DatabaseMetadataConfig.java` | Jackson POJO (`@Data`, `@JsonInclude(NON_NULL)`, `@JsonProperty` for hyphenated keys including `db-type`) |
| `markdown/code/DatabaseMetadataBlockTranslator.java` | Translates YAML fence → `HtmlBlock` (7-column table) |
| `controller/DatabaseMetadataController.java` | `POST /database-metadata/check` diff endpoint |
| `src/main/jte/database-metadata-diff.jte` | jte fragment template for the diff result |

### Keys, indexes and more

Besides the fields above, a block may have `table.schema`, `table.type: view`, per column
`nullable: false` and `default`, and:

```yaml
primary-key: [id]
foreign-keys:
- columns: [issuer_id]
  references: {table: issuer, columns: [id]}   # plus schema, when it is another one
indexes:
- columns: [isin]
  unique: true
```

The card then has a **Constraints** column and lists indexes and composite foreign keys.
`SchemaReader` reads all of this, and database comments, from JDBC metadata. Oracle returns comments
only when the driver's `remarksReporting` is on, which is not set here.

## Schema pages

`database/<name>.md` with `type: database-schema` documents one logical schema for all its
environments; `sources` lists them as `datasource/real-schema`. Served to agents by
`controller/DatabaseApiController` under `/api/v1/database` (see `/v3/api-docs`), with the work in
`service/SchemaPageService`, `SchemaDiff` (compare and merge) and `SchemaBlocks` (the fences).

- Blocks keep the datasource and schema of the first source; the others are for diff and sync.
- Sync rewrites only the blocks that differ, so YAML comments inside those are lost. It keeps
  descriptions, `values`, custom `java-type` while the DB type is unchanged, and type fields of other
  database products. Constraint and index names are not compared.
- A block that cannot be read, or has keys the app does not know, stops writes (422).
- Writes are refused while the page is open in the editor (409). Connections are always read only.
- The `/database` screen will not overwrite a schema page.

## Fetching Metadata into Markdown

 `POST /database/fetch-metadata` connects to a
configured datasource, introspects all matching tables via JDBC `DatabaseMetaData`, and writes a
single Markdown file containing one fenced `` ```database-metadata `` block per table.

**Request parameters:**

| Parameter | Required | Description |
|---|---|---|
| `configName` | yes | Datasource key from `config/datasource.yaml` |
| `targetName` | yes | Output filename stem - file is saved as `<docsDirectory>/database/<targetName>.md` |
| `schema` | no | Exact schema name (e.g. `PUBLIC`); defaults to all but the system schemas |
| `tablePattern` | no | JDBC table-name pattern (e.g. `ORD%`); defaults to `%` |

**Output:** One `` ```database-metadata `` block per table, sorted alphabetically, separated by a
blank line, in the file `<docsDirectory>/database/<targetName>.md`. All column names are
lowercased. The type field populated depends on the DB product:

| DB product | Type field written |
|---|---|
| H2 | `h2-type` |
| Oracle | `oracle-type` |
| Any other | `db-type` |

Type-string formatting and JDBC-type → Java-type mapping are handled by `JdbcTypeMapper`:
- Integer/boolean families: no size suffix (e.g. `INTEGER`, `BOOLEAN`)
- Decimal types: `TYPE(size,digits)` when `DECIMAL_DIGITS > 0`
- Other types: `TYPE(size)`
- H2 2.x `CLOB` is reported as `CHARACTER LARGE OBJECT` → `java.lang.String`

**Key files:**

| File                                     | Role |
|------------------------------------------|---|
| `markdown/code/databasemetadata/SchemaReader.java` | Reads tables, columns, keys and indexes |
| `controller/JdbcDatabaseController.java` | `GET /database` page + `POST /database/fetch-metadata` endpoint |
| `util/JdbcTypeMapper.java`               | `resolveTypeFieldName`, `formatType`, `toJavaType` static helpers |
| `src/main/jte/tools/database-metadata.jte`     | UI form (datasource selector, output name, schema/table pattern filters) |

## Comparing with another environment

A datasource in `config/datasource.yaml` may have a `type` and a `schema`. "Check against DB" offers every datasource
with the same type as the block's `table.datasource`, and reads the table from the chosen one's `schema`, or else the
block's `table.schema`. With no type, or only one of it, the check runs straight away. Checks are always read only.

- `GET /database-metadata/targets?datasource=..` lists the choices; `POST /database-metadata/check` takes `target`.
- The result reports what `SchemaDiff.compare` finds: columns, types, nullability, defaults, keys, indexes and
  table or view. Standard aliases (`varchar` and `character varying`) are one type, and a type written without a
  size allows any size. The agent API's diff and sync compare the same way.
- "Check all tables" (`static/js/schema-check.js`) appears on pages with two or more blocks and checks them one by one.
