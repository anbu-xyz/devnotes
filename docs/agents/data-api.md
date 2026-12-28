# Data Page API

Lets agents find pages with `data` blocks, read their queries and fetch rows. Described in the
OpenAPI document at `/v3/api-docs`. Agents can also create data pages and put queries in them.

## Opting a page in

`agent: true` in the front matter. Other pages are not listed and answer `404`. `description` and
`tags` are returned to help an agent choose. A data block may set `name` and `description`; neither
is part of the block id. A block without a name, or repeating one, is `block-N` by position.

## Endpoints

| Call | Returns |
|---|---|
| `GET /api/v1/data-pages?tag=&q=` | Opted-in pages with their block names; `q` matches path, tags or text |
| `GET /api/v1/data-pages/page?path=` | Markdown and, per block, datasource, query and parameters |
| `POST /api/v1/data-pages` | `{path, title, description, tags, blocks}` creates an opted-in page |
| `POST /api/v1/data-pages/blocks` | `{path, block: {name, datasource, query, parameters, heading, description}}` appends a block, returns its rows |
| `PATCH /api/v1/data-pages/blocks` | `{path, block, description, datasource, query, parameters}` changes a block |
| `GET /api/v1/data-pages/markdown?path=` | The page as plain Markdown with saved results; runs nothing |
| `POST /api/v1/data-pages/markdown` | `{path, refresh: "missing"\|"all"}` runs queries and GET calls first |
| `POST /api/v1/data-pages/results` | `{path, block, parameters, refresh}` → columns, rows, display, fetchedAt, truncated |

`rows` holds values, with currency columns converted; `display` holds the text the page shows.

Errors are `{"error": ...}`: `400` unknown, missing or ill-typed parameter; `404` page or block;
`422` unusable block; `423` datasource password not yet decrypted; `502` query failed.

## Rules

- `results` runs only the queries in the pages. Parameter values are bound, never pasted into SQL.
- Writing: an agent sends parts, not markdown, as markdown can run Groovy. Title, heading and page
  description are one plain line. A query must be a single `SELECT` or `WITH` (`SelectQuery`), on a
  datasource that is read only (the page runs it with that setting), with a default for every
  parameter, and it must run before anything is saved. Otherwise nothing changes.
- Only opted-in pages can be changed; new pages are opted in and never replace a file or go in
  `config/`. A page open in the editor is not written (`409`).
- Changing a block rewrites its YAML, keeping other settings but not comments.
- A `SELECT` can still call functions with side effects, so the database user's rights are the limit.
- Supplied values take precedence like URL parameters and do not change the page.
- Queries run in a read-only transaction where the driver allows, which is always rolled back. This
  does not undo DDL, or anything a driver commits itself: use a read-only database user.

## The Markdown view

`text/markdown`, for reading a whole page at once. Errors are JSON as above.

| Block or tag | Becomes |
|---|---|
| `data` | name, datasource, query, parameters, saved rows (first 100) and when they were fetched |
| `rest` | method, url and saved rows; headers and body are left out |
| `groovy-exec` | saved output, HTML converted to Markdown |
| `todo`, `parameter`, `database-metadata` | checklist and tables |
| `excalidraw` | the drawing's text labels |
| `[red]`, symbols, `[[page]]` | bold, the symbol, an ordinary link |
| Mermaid, PlantUML, `[groovy]`, other code | as written |

`GET` runs nothing. `POST` runs `data` queries on read-only datasources only and `GET` REST calls
only; it never runs scripts. A block that was not run says why. A REST `GET` may still change
something on the far side. `/page`, `q` searches and created pages use the source without the headers of `rest` blocks
(`RestHeaders`); urls and bodies stay. The file is not changed.

## Cached rows

Every `data` block, on the page or through the API, caches only its rows, in
`<page>.<key>.data.output` (JSON: column names and types, rows, `truncated`, `fetchedAt`). HTML is
built from it on each view, so formats, header, layout and exchange rates apply without re-querying.
The key covers source, query, parameter values and types, row limit, `columns-to-exclude` and
`options.columns`; hidden columns are not stored. Refresh and `refresh: true` replace the file, and
"clear cache" deletes it with the page's other `.output` files. HTML cached by earlier versions is
ignored.

## Key files

| File | Role |
|---|---|
| `controller/DataPageApiController` | Endpoints |
| `service/DataPageService` | Opt-in check, description, validation, results |
| `service/PageMarkdownService` | The Markdown view |
| `service/DataPageAuthoringService` | Creating pages and adding or changing blocks |
| `markdown/code/datablock/SelectQuery` | The single-select check |
| `markdown/code/datablock/DataBlocks` | Finds a page's blocks and their shared parameters (also used by refresh, edit, export) |
| `markdown/code/datablock/QueryParameters` | Parameter precedence, types and binding |
| `markdown/code/datablock/DataResult`, `DataResultStore` | JSON form and cache |
