# Markdown Processing and Inline Tags

## Markdown Processing Pipeline

1. Raw markdown text is parsed by **commonmark-java**.
2. `BlockTransform` passes each recognised code fence to its `BlockHandler`, which adds the rendered
   HTML next to it; the source stays, renamed `hidden-<type>`:
   - `` ```groovy-exec `` (YAML config header + `---` separator) → `CodeBlockTransformer` → `GroovyRenderer`
   - `` ```data `` → `DataBlockTranslator` (YAML config → named-parameter JDBC query → HTML table or jte template)
   - `` ```mermaid `` → `MermaidBlockTranslator`
   - `` ```plantuml `` → `PlantumlController` (rendered server-side to PNG via URL)
   - `` ```parameter `` → `ParameterBlockTranslator` (populates a shared `ParameterRegistry`)
   - `` ```database-metadata `` → `DatabaseMetadataBlockTranslator` (YAML schema doc → HTML card; optional live DB diff via HTMX)
   - `` ```todo `` → `TodoBlockTranslator` (YAML todo list → colour-coded HTML table; dual age + due-in thresholds; highest criticality wins)
   - `` ```rest `` → `RestBlockTranslator` (YAML HTTP config → executes request → JSONPath extraction → HTML table or jte template; output cached to disk)
3. **Inline transformers** walk every `Text` node in the AST and replace matched spans with
   custom `CustomNode` instances that are rendered by registered `HtmlNodeRendererFactory`
   implementations:
   - `[groovy]expression[/groovy]` → `GroovyInlineTransformer` → `GroovyInlineNode` → `GroovyInlineNodeRenderer`
   - `[red]text[/red]` → `RedTextTransformer` → `RedTextNode` → `RedTextNodeRenderer`
   - `[-v-]` / `[-x-]` / `[-w-]` / `[-s-]` / `[-a-]` → `SymbolTransformer` → plain `Text` replacement
   - `[[page]]` → `WikiLinkTransformer` → commonmark `Link` (runs after the other inline transformers)
4. The modified AST is rendered back to HTML and injected into the jte page template.

## The `mdtransform` package

`uk.anbu.devnotes.mdtransform` holds the handler interfaces, both transforms and the handlers that
need only the page or the docs folder. `ArchitectureSpec` (ArchUnit) keeps it free of other
application code, Spring and `java.sql`; anything a handler needs from the application is passed in.

- `BlockHandler` (browser) extends `MarkdownHandler` (Markdown view). Handlers that run things or
  need services are in the application: `CodeBlockTransformer` for HTML, `PageMarkdownService` for Markdown.
- To add a block: implement `BlockHandler`, then list it in `CodeBlockTransformer` and
  `PageMarkdownService`. Without `markdown()` the Markdown view shows the block's source.
- `RenderSnapshotSpec` compares the HTML of sample pages with what was recorded. After an intended
  change, run it with `-Dsnapshots.update=true` and review the diff.

## Markdown view (`MarkdownTransform`)

Plain Markdown for agents (see `data-api.md`). Only fences with a handler and the `[red]`, symbol and
`[[link]]` tags are replaced, by source position; all other text, code and typed HTML are kept.
Generated text is not processed again. `[groovy]` stays as written.

## Inline Groovy Expressions (`GroovyInlineTransformer`)

The `[groovy]expression[/groovy]` tag can appear anywhere inside a `Text` node - paragraphs,
headings, list items, bold/italic runs, etc.  The content is executed via `ScriptEnvironment`
and the `toString()` of the result is injected as an inline HTML element.

**Behaviour:**

| Situation | Rendered as |
|---|---|
| Successful evaluation | `<span class="groovy-inline">result</span>` |
| Runtime error (exception) | `<span class="groovy-inline-error" title="error message">⚠</span>` |
| `null` result | `<span class="groovy-inline"></span>` (empty span) |
| Unclosed `[groovy]` (no `[/groovy]`) | Left as literal text - not evaluated |
| Inside a backtick code span | Never evaluated - commonmark parses code spans as `Code` nodes, not `Text` |

HTML special characters in the result are HTML-escaped by the renderer before output.

**Key files:**

| File | Role |
|---|---|
| `markdown/groovy/GroovyInlineTransformer.java` | Walks `Text` nodes; splits on `[groovy]` / `[/groovy]`; delegates evaluation to `ScriptEnvironment`; inserts `GroovyInlineNode` or `Text` siblings |
| `markdown/groovy/GroovyInlineNode.java` | `CustomNode` subclass holding the result string and an `isError` flag |
| `markdown/groovy/GroovyInlineNodeRenderer.java` | `NodeRenderer` that emits `<span class="groovy-inline">` or `<span class="groovy-inline-error">` |

## Inline Red Text (`RedTextTransformer`)

The `[red]text[/red]` tag wraps the enclosed text in a `<span class="color-red">`.  It can
appear inside any `Text` node and follows the same pattern as `GroovyInlineTransformer`.

**Behaviour:**

| Situation | Rendered as |
|---|---|
| Normal usage | `<span class="color-red">text</span>` |
| Unclosed `[red]` (no `[/red]`) | The remainder of the text node is treated as plain text |

**Key files:**

| File | Role |
|---|---|
| `mdtransform/tag/RedTextTransformer.java` | Walks `Text` nodes; splits on `[red]` / `[/red]`; inserts `RedTextNode` siblings |
| `mdtransform/tag/RedTextNode.java` | `CustomNode` subclass holding the literal string |
| `mdtransform/tag/RedTextNodeRenderer.java` | `NodeRenderer` that emits `<span class="color-red">` |

## Internal Links (`WikiLinkTransformer`)

`[[Page]]` links to another page in the docs folder; `.md` is optional and names are matched ignoring
case. `[[Page|shown text]]` sets the link text (write `\|` inside a table).

**Lookup order** (`WikiPageIndex`):

1. A bare name: the folder of the current page.
2. An exact path from the docs root (the only rule for a name containing `/`, besides step 4).
3. A bare name: that file name in any folder. The shortest path wins and the link's tooltip lists the others.
4. No match: a link with class `missing-page`, leading to the "create this file?" screen. A bare name
   would be created in the current page's folder.

- Left as literal text: code spans and blocks, names containing `..` or `:`, and anything inside `[red]...[/red]`.
- No second link is made inside an ordinary link or an image.
- Not supported: `#heading` anchors, `![[embeds]]`, todo-block descriptions and flash cards.
- Hidden folders and `node_modules` are not searched. The folder is read only when a page has a link.
- `TodoModifier` undoes the Markdown renderer's escaping of `[[...]]` when it rewrites the todo file.

**Key files:**

| File | Role |
|---|---|
| `mdtransform/tag/WikiLinkTransformer.java` | Splits `Text` nodes on `[[...]]` and inserts `Link` nodes |
| `mdtransform/tag/WikiPageIndex.java` | Finds the page a name refers to |

## Symbol Shortcuts (`SymbolTransformer`)

`SymbolTransformer` is a stateless inline transformer that replaces mnemonic token strings with
Unicode symbols in every `Text` node of the AST.  It is invoked directly (not via a
`CustomNode`) - the `Text` node literal is simply rewritten in-place.

**Token map:**

| Token   | Replacement | Meaning               |
|---------|-------------|-----------------------|
| `[-v-]` | `✓`         | Check / success       |
| `[-x-]` | `✗`         | Cross / failure       |
| `[-w-]` | `⚠`         | Warning               |
| `[-s-]` | `★`         | Star / highlight      |
| `[-a-]` | `➤`         | Arrow / pointer       |

**Behaviour:**

| Situation | Result |
|---|---|
| Token found in a `Text` node | Token replaced with the Unicode symbol; a new `Text` node is inserted and the old one unlinked |
| Multiple tokens in the same node | All replacements applied in a single pass |
| Token inside a backtick code span | Never substituted - commonmark parses code spans as `Code` nodes, not `Text` |
| Token inside a fenced code block | Never substituted - fenced blocks are `FencedCodeBlock` nodes |

**Key files:**

| File | Role |
|---|---|
| `mdtransform/tag/SymbolTransformer.java` | Walks all `Text` nodes recursively; replaces all matching tokens; does not use `CustomNode` |

## Image sizes in the doc viewer

`static/js/image-size.js` and `css/image-size.css`, loaded by `render/markdown.jte` only, so slides and their PDF
are unaffected. Each `#markdownViewer img` is wrapped in `span.sized-image`, around its link when the link holds
nothing else. There is a `⋮` button while the shown size differs from the natural size (`ResizeObserver`), visible on hover
or keyboard focus. It opens
the image in a `<dialog>` at natural size. Covered by `ImageSizeIT`.
