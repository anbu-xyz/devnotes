# Data Blocks

Data blocks use a YAML mini-language inside a `` ```data `` fence:

```yaml
source: myDatasource          # references datasource.yaml key; read only unless it says readOnly: false
query: SELECT * FROM users WHERE id = :userId
parameters:
  userId:
    value: 42
    type: integer
options:
  columns: [id, name, email]
  row-limit: 50
column-formats:               # optional per-column display formats
  amount:
    number-format: "#,##0.00"   # java.text.DecimalFormat pattern
  rate:
    number-format: "0.00000"
```

A query's rows are cached as JSON and the HTML is built from them on each view; see
[data-api.md](data-api.md#cached-rows). The block id (`data-datablock-id`) is a checksum of the
config (without `name` and `description`), the shared parameters and `__exchangeRatesVersion`.

## Currency-Symbol Column Conversion

When a data block column name starts with a recognised currency symbol, every non-null cell value
is automatically converted to the target currency and displayed as a formatted number.

| Column prefix | Unicode | Target currency | Example column name |
|---|---|---|---|
| `$` | U+0024 | USD | `$balance` |
| `£` | U+00A3 | GBP | `£nav` |
| `€` | U+20AC | EUR | `€revenue` |

**Wire format** expected in each cell: `CCC <number>` where `CCC` is an ISO 4217 alphabetic
code (e.g. `GBP 200`, `EUR 1234.56`).  Negative amounts are supported.

**Rendering rules:**

1. Null / blank cell → rendered as `(null)` - no conversion attempted.
2. Malformed value (no space, unknown ISO code, non-numeric amount) → `<td class="data-block-currency-error">` (red).
3. Same currency as target → formatted as number directly - no rate lookup.
4. Different currency → `ExchangeRates.getExchangeRate(srcCurrency, targetCurrency)` called.
   - Rate found: `converted = amount × rate`; rendered as `<td class="data-block-number">`.
   - Rate absent: `<td class="data-block-no-rate" title="No exchange rate configured for ...">` (amber, `cursor:help`).
5. `column-formats` `number-format` pattern is applied to the converted result if present;
   otherwise `DecimalFormat("#,##0.00")` is used.

Column headers are displayed as-is, including the symbol prefix.

**Rate changes:** conversion happens when the HTML is built, so a new rate shows on the next view
without running the query. The rates version is part of the block id only.

**Key files:**

| File | Role |
|---|---|
| `markdown/code/DataBlockTranslator.resolveTargetCurrency` | Maps column prefix to target ISO code |
| `markdown/code/DataBlockTranslator.currencyCell` | Performs lookup and formats the cell |
| `cash/ExchangeRates.java` | Static in-memory rate map; `getExchangeRate` derives cross-rates |
| `service/ExchangeRateService.java` | Loads/saves `exchange-rates.yaml`; drives `ExchangeRates` mutations |
| `static/css/style.css` | `.data-block-no-rate` (amber) and `.data-block-currency-error` (red) classes |

## Column Formats (`column-formats`)

`column-formats` is an optional top-level key in a data block that maps column names
(case-insensitive) to a `ColumnFormatConfig`:

| Sub-key | Type | Description |
|---|---|---|
| `number-format` | `java.text.DecimalFormat` pattern | Applied to any `Number` value in that column, e.g. `"#,##0.00"` |
| `template` | text with `{value}` / `{column}` | Replaces the cell text; placeholders get the formatted values |
| `link` | address with placeholders | Wraps the cell in a link; values are raw and URL-encoded, unless the link is a single placeholder. Only `http`, `https`, `mailto`, `/...` |
| `format` | `json-pretty` | Indents a JSON object or array, after `template` |

The last three are not applied to null or blob values, are not in the block id when unset, and keep a
single column from being combined into one line. They do not affect the rows cache or the Excel export.
The data page API's `display` has the text after them, without the link.

Columns without an entry fall back to the existing defaults (`%,.2f` for float/decimal types,
plain `toString()` for integers). The design is intentionally open for future format types
(`date-format`, ...) by adding fields to `ColumnFormatConfig`.

**Key files:**

| File | Role |
|---|---|
| `markdown/code/datablock/YamlCodeblockConfig.ColumnFormatConfig` | POJO holding format fields |
| `markdown/code/DataBlockTranslator.rowCell` | Applies formats to one cell of a row |
| `markdown/code/datablock/ColumnFormatter` | Placeholders, link safety, JSON indenting |
| `markdown/code/DataBlockTranslator.findFormatConfig` | Case-insensitive column-name lookup |

## Parameter Registry

`ParameterBlockTranslator` processes `` ```parameter `` blocks first and stores named values in a
request-scoped `ParameterRegistry`. These shared parameters are automatically merged into every
subsequent `DataBlockTranslator` execution on the same page (shared params **override** YAML-local
params). The registry is seeded with the page's URL parameters (all but `filename` and `edit`), which
therefore win over `parameter` blocks; between blocks the first value of a name wins, and a name with
no value is not stored. A YAML-local `type` still applies to an overriding value.

The rendered table carries the shared params in `data-datablock-params` (combined single-column
results too), because Refresh and Export hash them to find the block. Edit sends the URL parameters
as `urlParams` and replays the `parameter` blocks. User-facing description: README, "Query parameters".

## Read-only datasources

All JDBC connections are opened by `service/DatasourceConnections.run`. `DataSourceConfig.readOnly`
defaults to true (also when `datasource.yaml` does not have it); the connection is then marked read
only and rolled back after the work. The data page API passes `forceReadOnly`. On `/config` the
checkbox is followed by a hidden `false` with the same name, so unchecking it posts a value.

## Dates and times

`DateTimeValues.read` turns date-and-time values into text as each row is read, so the page, agent API and Excel
export agree. A date with no time shows as `2024-03-15`, otherwise `2024-03-15 14:30:00` with any fraction of a
second. Types with a time zone add the offset or zone name. Results saved before a change here keep their old
text until refreshed.

`OracleDatesIT` checks this against Oracle in Docker: `mvn verify -Poracle`.
