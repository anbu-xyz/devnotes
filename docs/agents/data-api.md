# Data Page API

Lets agents find pages with `data` blocks, read their queries and fetch rows. Described in the
OpenAPI document at `/v3/api-docs`.

## Opting a page in

`agent: true` in the front matter. Other pages are not listed and answer `404`. `description` and
`tags` are returned to help an agent choose. A data block may set `name` and `description`; neither
is part of the block id. A block without a name, or repeating one, is `block-N` by position.

## Endpoints

| Call | Returns |
|---|---|
| `GET /api/v1/data-pages?tag=&q=` | Opted-in pages with their block names; `q` matches path, tags or text |
| `GET /api/v1/data-pages/page?path=` | Markdown and, per block, datasource, query and parameters |
| `POST /api/v1/data-pages/results` | `{path, block, parameters, refresh}` → columns, rows, display, fetchedAt, truncated |

`rows` holds values, with currency columns converted; `display` holds the text the page shows.

Errors are `{"error": ...}`: `400` unknown, missing or ill-typed parameter; `404` page or block;
`422` unusable block; `423` datasource password not yet decrypted; `502` query failed.

## Rules

- Only the queries in the pages run. Parameter values are bound, never pasted into SQL.
- Supplied values take precedence like URL parameters and do not change the page.
- Queries run in a read-only transaction where the driver allows, which is always rolled back. This
  does not undo DDL, or anything a driver commits itself: use a read-only database user.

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
| `markdown/code/datablock/DataBlocks` | Finds a page's blocks and their shared parameters (also used by refresh, edit, export) |
| `markdown/code/datablock/QueryParameters` | Parameter precedence, types and binding |
| `markdown/code/datablock/DataResult`, `DataResultStore` | JSON form and cache |
