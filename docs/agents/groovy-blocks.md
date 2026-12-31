# Groovy Blocks

Scripts run in a plain `GroovyShell`, **not a sandbox**: a script can do anything the app can.

Scripts have a `globalConfig` variable for settings and datasources; see [script-execution.md](script-execution.md).

### YAML-header format

The fence info string is `groovy-exec`.  The block body contains a YAML config header
followed by `---` on its own line, then the Groovy script:

```
```groovy-exec
output: html
cache-enabled: false
controls-enabled: true
---
"<div>Hello</div>"
```
```

| YAML field         | Values                                                                  | Default | Description                                      |
|--------------------|-------------------------------------------------------------------------|---------|--------------------------------------------------|
| `output`           | `html` / `markup` / `text` / `code-block` / `csv-table` / `csv-table-with-header` | `html`  | How the script return value is rendered          |
| `cache-enabled`    | `true` / `false`                                                        | `true`  | `false` → re-execute on every render, no cache   |
| `controls-enabled` | `true` / `false`                                                        | `true`  | `false` → suppress the ⋮ context-menu button     |

If the `---` separator is absent the entire body is treated as the script with default config.

The output is the script's return value; `println` is not captured.

### `output: markup`

The script builds HTML with Groovy's `MarkupBuilder`, bound as `html`, and the return value is ignored:

```groovy
html.table(class: 'demo') {
    ['a', 'b'].each { name -> tr { td(name) } }
}
```

Text and attribute values are escaped; `html.mkp.yieldUnescaped(...)` adds raw HTML. At the top level
only `html.tag` works; inside a tag's closure any unknown method name becomes a tag, as usual with
`MarkupBuilder`. Everything else treats the output as `html` output.

### Groovy block context menu (Refresh / Source)

Every rendered groovy output is wrapped in a `<div class="groovy-block" data-groovy-id="...">`.
The ID is the first 16 hex characters of the SHA-256 hash of the **full block literal** (YAML
header + script).  `CodeBlockTransformer`
computes this via `FileBasedCache.generateHash(literal)` and calls
`GroovyRenderer.renderResultWrapped(..., groovyId)`.

The JavaScript function `setupGroovyBlockControls()` dynamically injects a **⋮** button and a
two-item dropdown into every `.groovy-block`:

| Menu item | Behaviour |
|---|---|
| **Refresh** | POSTs `{markdownFile, groovyId}` to `POST /groovy/fragment`; replaces the `.groovy-block` div with the returned HTML. |
| **Source** | Walks `previousElementSibling` to find the adjacent `<pre><code class="language-hidden-groovy-exec">` and toggles its visibility. |

`GroovyRefreshController` (`POST /groovy/fragment`):
1. Reads the markdown file.
2. Walks all `FencedCodeBlock` nodes whose `info` is `"groovy-exec"`.
3. Matches by `generateHash(literal)` where `literal` is the full block body.
4. Calls `GroovyRenderer.renderResultFresh(...)` which deletes the cache file then re-executes.
5. Returns the new `<div class="groovy-block">` HTML fragment.

**Config parsing internals (`GroovyRenderer`):**

| Method | Role |
|---|---|
| `parseYamlConfig(literal)` | Splits on `\n---\n`; deserialises YAML header into `GroovyCodeblockConfig` |

**Key files:**

| File | Role |
|---|---|
| `markdown/code/groovyblock/GroovyCodeblockConfig.java` | Jackson POJO (`output`, `cache-enabled`, `controls-enabled`) for YAML-header deserialisation |
| `module/GroovyRenderer.java` | `renderResultWrapped` - wraps output in groovy-block div; `renderResultFresh` - deletes cache then re-executes; `parseYamlConfig` - parses YAML header; `convertNodeToHtml` - serialises any AST node to HTML |
| `markdown/code/CodeBlockTransformer.java` | Computes `groovyId` via `FileBasedCache.generateHash`; calls `renderResultWrapped`; matches `"groovy-exec"` fence info |
| `controller/GroovyRefreshController.java` | `POST /groovy/fragment` - find-by-hash (at any depth, so also in lists and quotes), force-refresh, return HTML fragment; `POST /groovy/edit` - inline block edit (replace source, re-render, return fragment + `X-File-Last-Modified`) |
| `util/FileBasedCache.java` | `generateHash` (now `public`) - 16-char SHA-256 hex used as block ID and cache-file suffix |
| `static/js/markdown.js` | `setupGroovyBlockControls`, `setupGroovyBlockMenuToggle`, `setupGroovyBlockActionHandler`, `showGroovyError`, `setGroovyBlockBusy` |
| `static/css/style.css` | `.groovy-block`, `.groovy-block-controls`, `.groovy-block-menu`, `.groovy-block-more-btn`, `.groovy-text-output` |

---
