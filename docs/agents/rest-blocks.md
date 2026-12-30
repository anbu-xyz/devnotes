# REST Blocks

REST blocks use a YAML mini-language inside a `` ```rest `` fence to execute an HTTP request,
parse the JSON response, and render the result as an HTML table.

```yaml
url: https://api.example.com/todos
method: GET                     # GET | POST | PUT | PATCH | DELETE  (default: GET)
headers:
  Authorization: "Bearer token"
  Accept: application/json
body: '{"filter":"active"}'      # optional; used for POST/PUT/PATCH
timeout-seconds: 30              # optional; default 30
tls-verify: true                 # optional; default true (false skips cert and host name checks)
jsonpath: "$[*]"                 # optional JSONPath expression
options:
  columns: [id, title, completed]
  row-limit: 50
column-formats:
  price:
    number-format: "#,##0.00"
output:                          # optional; same jte template mechanism as data blocks
  template-type: jte
  template: |
    @param java.util.List<java.util.Map<String,Object>> rows
    ...
```

**Rendering** (`RestBlockTranslator`): Parses the YAML into a `RestCodeblockConfig` POJO, executes
the HTTP request via `java.net.http.HttpClient`, optionally applies a Jayway JSONPath expression,
normalises the result to `List<Map<String,Object>>`, then builds a j2html table
(`div.rest-block > table.rest-block-table`).  Cell values that are JSON objects or arrays are
rendered as nested `table.rest-block-nested-table` elements rather than raw JSON strings.

**Caching**: Results are cached to `<mdFileNoExt>.<checksum>.rest.output` (JSON: rows and `fetchedAt`; the HTML or template is applied on each view) next to the markdown file.
The checksum is a SHA-256 hash of the serialised `RestCodeblockConfig`.  The cache is read on
every page render and bypassed only on an explicit Refresh action.

**Row normalisation** (`normalizeToRows`):

| Extracted type | Normalised to |
|---|---|
| `List<Map>` | Used directly |
| `List` of scalars | Each element wrapped as `{"value": element}` |
| Single `Map` | Single-element list |
| Scalar | `[{"value": scalar.toString()}]` |

**Context menu**: Every rendered REST block gets a **⋮** button (injected by `setupRestBlockControls()`
in `markdown.js`):

| Menu item | Behaviour |
|---|---|
| **Refresh** | POSTs `{markdownFile, restblockId}` to `POST /restblock/fragment`; deletes cache file; re-executes; replaces the block. |
| **Source** | Toggles the adjacent `<pre><code class="language-hidden-rest">` visibility. |

**Key files:**

| File | Role |
|---|---|
| `markdown/code/restblock/RestCodeblockConfig.java` | Jackson POJO (`@Data`, `@JsonIgnoreProperties`) with `checksum()` method; nested `RestOptions`, `ColumnFormatConfig`, `Output` |
| `markdown/code/RestBlockTranslator.java` | Stateless translator; `translate`, `executeHttpRequest`, `extractWithJsonPath`, `normalizeToRows`, `buildHtmlTable`, `buildFromTemplate`, `cacheFilePath` |
| `controller/RestBlockRefreshController.java` | `POST /restblock/fragment` - find matching block by checksum (at any depth, so also in lists and quotes), delete cache, re-execute, return HTML fragment |
| `static/css/style.css` | `.rest-block*` classes (table, nested table, error, status row, ⋮ controls/menu); `pre:has(> code.language-hidden-rest)` hides source by default |
| `static/js/markdown.js` | `setupRestBlockControls`, `setupRestBlockMenuToggle`, `setupRestBlockActionHandler`, `showRestBlockError`, `setRestBlockBusy` |
| `test/.../RestBlockTranslatorSpec.groovy` | 26 Spock feature methods (GET/POST, JSONPath, columns, row-limit, headers, HTTP errors, malformed JSON, nested tables, caching, number-format, jte template, normalizeToRows unit tests) |
| `test/.../RestBlockRefreshControllerSpec.groovy` | 6 Spock feature methods (happy path, 404, 400 on missing fields, cache invalidation) |
