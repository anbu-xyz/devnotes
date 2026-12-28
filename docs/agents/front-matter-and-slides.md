# Front-Matter and Slides

## YAML Front-Matter (`FrontMatterParser`)

Any `.md` file may begin with a YAML front-matter block delimited by `---` lines.
The block is parsed by the `commonmark-ext-yaml-front-matter` extension (already a project
dependency) via `YamlFrontMatterVisitor`.

**Recognised fields:**

| Field | Type | Effect |
|---|---|---|
| `title` | `String` (first value) | Overrides the filename-derived `<title>` tag and the shell page heading |
| `tags` | `List<String>` | Rendered as `<span class="fm-tag">` pill badges above the document body |
| `description` | `String` (first value) | Rendered as `<p class="fm-description">` italic summary line below the tags |
| `type` | `String` (first value, default `"wiki"`) | Page type; does not affect rendering by itself; `isEmpty()` treats `"wiki"` as the default/absent state |
| *(any other key)* | `List<String>` | Stored in `FrontMatter.extra` - ignored by the renderer, available for future use |

**Processing pipeline:**

1. `MarkdownRenderer.convertMarkdown` parses the AST with `YamlFrontMatterExtension` enabled
   (which suppresses the `---` block from the rendered HTML automatically).
2. `FrontMatterParser.parse(document)` runs a `YamlFrontMatterVisitor` over the parsed AST and
   returns a `FrontMatter` record.
3. The method now returns `MarkdownRenderResult` (wrapping `html` + `frontMatter`) instead of
   a raw `String`.
4. `MarkdownController.markdownViewer` unwraps the result, overrides `title` with
   `frontMatter.title()` when non-null, and passes `frontMatter` to `markdown-viewer.jte`.
5. `MarkdownController.fetchMarkdownContent` calls `FrontMatterParser.parseText` (cheap -
   minimal parser, no transformers) on the raw file bytes to override the shell `<title>` tag
   served in the outer `markdown.jte` page.
6. `markdown-viewer.jte` renders a `<div class="fm-metadata">` block (tags + description)
   immediately before `$unsafe{htmlContent}` when `!frontMatter.isEmpty()`.

**Key files:**

| File | Role |
|---|---|
| `types/FrontMatter.java` | Record: `title`, `tags`, `description`, `extra`; `empty()` / `from(Map)` factories; `isEmpty()` |
| `types/MarkdownRenderResult.java` | Record wrapping `html` (String) and `frontMatter` (FrontMatter) |
| `markdown/FrontMatterParser.java` | `parse(Node)` - uses `YamlFrontMatterVisitor` on existing AST; `parseText(String)` - builds minimal parser |
| `module/MarkdownRenderer.java` | `convertMarkdown` now returns `MarkdownRenderResult` |
| `controller/MarkdownController.java` | Unwraps result; overrides title; passes `frontMatter` to templates |
| `jte/render/markdown-viewer.jte` | Renders `fm-metadata` div (tags + description) when front-matter is present |
| `static/css/style.css` | `.fm-metadata`, `.fm-tags`, `.fm-tag` (teal pill), `.fm-description` (italic muted) |
| `test/.../FrontMatterParserSpec.groovy` | 17 Spock feature methods covering `FrontMatter.from`, `isEmpty`, `parseText` |

---

## Slides / Presentation (`SlidesParser` / `SlidesRenderer`)

When a markdown file contains `type: slides` in its YAML front-matter, `MarkdownController`
routes the request through the slides pipeline instead of the normal wiki viewer.

**Detection:** `"slides".equals(frontMatter.type())` - checked in both `markdownViewer` (HTMX
fragment) and `fetchMarkdownContent` (outer shell).

**Deck-level settings** are read from `FrontMatter.extra` by `DeckMetadata.from(FrontMatter)`:

| extra key | Type | Effect |
|---|---|---|
| `theme` | `String` | CSS `data-theme` attribute on `.slide-deck` |
| `paginate` | `"true"/"false"` | Renders a `.slide-page-number` in each slide |
| `headingDivider` | `List<String>` (integers) | Heading levels that auto-split slides |
| `background` | `String` | Default background for all slides |
| `class` | `String` | Default CSS class added to every slide section |
| `lang` | `String` | HTML `lang` attribute |

**Per-slide metadata** is parsed from a YAML block that appears as a segment between two `---`
separators. `SlideMetadata.tryParse(segment)` uses Jackson YAML; returns `Optional.empty()` when
parsing fails or when no known fields (`title`, `class`, `background`, `notes`, `layout`) are
found (so unknown-field YAML is treated as slide content, not metadata).

**Parsing algorithm (`SlidesParser.parse`):**

1. Parse front-matter → `DeckMetadata`.
2. `stripFrontMatter(text)` - remove the `---...---` front-matter block from the raw text.
3. Split stripped body on `(?m)^---$` → list of segments.
4. Walk segments with a state machine: if a segment parses as `SlideMetadata`, hold it as
   `pendingMeta`; otherwise it is slide content. Apply heading-divider splitting within each
   content segment, then extract `note:` speaker notes.
5. Combine `pendingMeta.notes()` and reveal-style `note:` section into `Slide.speakerNotes`.

**Rendering (`SlidesRenderer.render`):** For each `Slide`, calls
`markdownRenderer.convertMarkdown` on `slide.rawMarkdown()`, wraps the HTML in
`<section class="slide">` via j2html, appends `<aside class="slide-notes">` when speaker notes
are present, and optionally adds `.slide-page-number`. All sections are wrapped in
`<div class="slide-deck" data-theme="...">`.

Because `SlidesRenderer` calls the full `MarkdownRenderer` pipeline for every slide, all standard
code fences work inside slides - including `` ```mermaid ``.  The rendered `<div class="mermaid">`
element is processed by the Mermaid ESM library loaded in `slides.jte`.

**Mermaid in slides - timing:** `slides.jte` imports the Mermaid ESM module and, once it is
initialised, dispatches a `mermaidReady` custom event on `window`.  The inline script in
`slides-viewer.jte` calls `mermaid.run()` immediately if the library is already available, or
registers a one-shot `mermaidReady` listener if the CDN import is still in-flight.  This
eliminates the race condition that would otherwise cause diagrams to render as blank divs.

**HTMX shell:** `fetchMarkdownContent` renders `render/slides.jte` (instead of `markdown.jte`)
which loads `slides.css` + `slides.js` and fires an HTMX trigger to load `slides-viewer.jte`.

**Navigation (`slides.js`):** `window.SlidesController.init(deckEl, totalSlides)` activates
keyboard navigation (`←↑`/`→↓Space`), note toggle (`n`), fullscreen (`f`), and wires the
nav bar buttons.

### Export to PDF

The **PDF** button (or Ctrl+P) prints the deck through the browser; choose "Save as PDF". There is no
server-side PDF generation.

- One 1280×720 page per slide with the on-screen theme. Speaker notes and buttons are left out.
- `slides-print.js` adds `.printing` to `<html>`, shows every slide and shrinks (`zoom`) any whose content
  does not fit, including code that only scrolls on screen.
- The button first waits (up to 10 s) for diagrams, images and fonts. Ctrl+P does not wait.
- Mermaid and Excalidraw stay vector; zoomed Mermaid diagrams are printed at 100%.
- Tested in Chromium only (`SlidesPdfIT`).

**Key files:**

| File | Role |
|---|---|
| `static/js/slides-print.js` | `window.SlidesPrint` - `ready`, `prepare`, `restore`, `print` |
| `types/DeckMetadata.java` | Record: `theme`, `paginate`, `headingDivider`, `background`, `cssClass`, `lang`; `from(FrontMatter)` factory |
| `types/SlideMetadata.java` | Record: `title`, `cssClass`, `background`, `notes`, `layout`; `tryParse(String)` using Jackson YAML |
| `types/Slide.java` | Record: `slideIndex`, `rawMarkdown`, `metadata`, `speakerNotes` |
| `types/SlidesDeck.java` | Record: `deckMetadata`, `slides` |
| `markdown/slides/SlidesParser.java` | `parse(String)` - full pipeline; `stripFrontMatter`, `applyHeadingDivider`, `extractRevealNotes`, `removeRevealNoteLines` (all package-visible for testing) |
| `module/SlidesRenderer.java` | Renders `SlidesDeck` → HTML string via j2html + `MarkdownRenderer` per slide |
| `DevnotesContext.java` | `@Bean SlidesRenderer slidesRenderer(MarkdownRenderer)` |
| `controller/MarkdownController.java` | Branches on `type:slides` in `markdownViewer` and `fetchMarkdownContent` |
| `jte/render/slides.jte` | Outer HTML shell for presentations (no EasyMDE; loads `slides.css` + `slides.js`) |
| `jte/render/slides-viewer.jte` | HTMX fragment: `$unsafe{slidesHtml}` + nav bar; triggers `SlidesController.init` |
| `static/css/slides.css` | `.slide-deck`, `.slide`, `.slide.active`, `.slide-content`, `.slide-notes`, `.slide-navigation`, `.slide-nav-btn`, `.slide-counter`, `.slide-page-number`; data-theme variants; `.slide .mermaid` and `.slide .mermaid svg` for diagram layout |
| `static/js/slides.js` | `window.SlidesController` - `init`, `goto`, `next`, `prev`, `toggleNotes`, `toggleFullscreen`; keyboard handler |
| `test/.../SlidesParserSpec.groovy` | 26 Spock feature methods covering parser, heading-divider, speaker notes, canonical example |
| `test/.../SlidesControllerSpec.groovy` | 8 Spock feature methods - slides shell, viewer, slide count, per-slide class, speaker notes, title override, mermaid rendering |

---
