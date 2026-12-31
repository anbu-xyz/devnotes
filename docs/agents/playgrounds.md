# Playgrounds

## Mermaid Playground (`MermaidPlaygroundController`)

A browser-based split-pane editor for authoring and previewing Mermaid diagrams interactively.

`GET /mermaid-playground` renders the playground page.  The editor content is autosaved to
`<docsDirectory>/config/mermaid/last-edited.mmd` on every keystroke (debounced).

**Endpoints:**

| Method | Path | Description |
|---|---|---|
| GET | `/mermaid-playground` | Renders split-pane editor; restores autosaved content |
| POST | `/mermaid-playground/autosave` (text/plain) | Saves current content to `config/mermaid/last-edited.mmd` |
| POST | `/mermaid-playground/save` (text/plain, `?savePath=`) | Saves content to an arbitrary path within docs root (path-traversal protected) |

**Key files:**

| File | Role |
|---|---|
| `controller/MermaidPlaygroundController.java` | GET + 2× POST endpoints; autosave path logic |
| `src/main/jte/render/mermaid-playground.jte` | Split-pane UI (editor, live Mermaid preview, save/save-as, fullscreen, download SVG, reset) |
| `static/js/mermaid-zoom.js`, `static/css/mermaid-zoom.css` | Zoom buttons and drag-to-pan on every rendered Mermaid diagram (playground, pages, `.mmd` files, slides) |
| `test/.../MermaidPlaygroundControllerSpec.groovy` | Spock specs: default content, autosave, save-as, path-traversal rejection, template error |

---

## Groovy Playground (`GroovyPlaygroundController`)

A browser-based split-pane editor for writing and executing Groovy scripts with a live rendered
output panel.  Mirrors the render modes available in `groovy-exec` fenced code blocks.

`GET /groovy-playground` renders the playground page.  The script and selected render mode are
autosaved to `<docsDirectory>/config/groovy-playground/` on every keystroke (debounced).

**Render mode combo box** (top of editor panel): `text`, `html`, `code-block`, `csv-table`,
`csv-table-with-header`.  The selected mode is persisted both server-side
(`last-render-mode.txt`) and in the browser's `localStorage`.

**Endpoints:**

| Method | Path | Description |
|---|---|---|
| GET | `/groovy-playground` | Renders split-pane editor; restores autosaved script and render mode |
| POST | `/groovy-playground/autosave` (JSON `{script, renderMode}`) | Saves script to `config/groovy-playground/last-edited.groovy` and mode to `last-render-mode.txt` |
| POST | `/groovy-playground/save` (text/plain, `?savePath=`) | Saves script to an arbitrary path within docs root (path-traversal protected) |
| POST | `/groovy-playground/execute` (JSON `{script, renderMode}`) | Executes script via `GroovyRenderer.executeToHtml`; returns rendered HTML (errors embedded in `<pre>`, never 500) |

The script re-executes automatically as the user types (debounced 800 ms); **Ctrl+Enter**
triggers an immediate run without waiting for the debounce.

The Groovy and JavaScript playgrounds share `static/js/playground.js` and `static/css/playground.css`. The page
sets `data-playground` on `<body>`; default mode, default script and running while typing are per playground there.

**Key files:**

| File | Role |
|---|---|
| `controller/GroovyPlaygroundController.java` | GET + 3× POST endpoints; autosave and execute logic |
| `module/GroovyRenderer.java` | `executeToHtml(script, targetType)` - executes script via `ScriptEnvironment`, converts output to HTML; errors embedded in `<pre>` block |
| `src/main/jte/render/groovy-playground.jte` | Split-pane UI (render-mode select, editor, live output preview, save/save-as, Ctrl+Enter shortcut, reset) |
| `test/.../GroovyPlaygroundControllerSpec.groovy` | 11 Spock specs: default content, autosave, save-as, path-traversal rejection, execute for all render modes, error embedding, template error |

---

## JavaScript Playground (`JavascriptPlaygroundController`)

Runs scripts with the `node` on the app's `PATH` (`module/NodeRunner`: absolute `PATH` entries only,
30 s timeout that also kills child processes, 1 MB of output per stream). The script goes to `node -`
in the docs folder, so it is CommonJS and `require` resolves from there. Scripts are not sandboxed.
Unlike the Groovy playground it runs only on Run or Ctrl+Enter, not while typing.

| Method | Path | Description |
|---|---|---|
| GET | `/javascript-playground` | The page; says so and disables Run when there is no `node` |
| POST | `/javascript-playground/autosave` (JSON) | Saves to `config/javascript-playground/` |
| POST | `/javascript-playground/save` (text/plain, `?savePath=`) | Saves inside the docs folder |
| POST | `/javascript-playground/execute` (JSON `{script, renderMode}`) | HTML of what was printed, then errors |

Modes: `text`, `html`, `csv-table`, `csv-table-with-header`, converted by `GroovyRenderer.outputToHtml`.
Specs that need `node` are skipped without it.

---

## Excalidraw Playground (`ExcalidrawPlaygroundController`)

The Excalidraw editor, autosaved to `<docsDirectory>/config/excalidraw/last-edited.excalidraw`.

| Method | Path | Description |
|---|---|---|
| GET | `/excalidraw-playground` (`?file=`) | Opens the named drawing, or the autosaved one |
| POST | `/excalidraw-playground/autosave` (text/plain) | Saves the draft |
| POST | `/excalidraw-playground/save` (text/plain, `?savePath=`) | Saves a `.excalidraw` file inside the docs folder |

Pages embed a drawing with an `excalidraw` code block holding either a file path (from the docs
folder) or the scene JSON. `ExcalidrawBlockTranslator` renders the block,
`static/js/excalidraw-view.js` draws it, and the bundle is loaded only when a page has a drawing.
