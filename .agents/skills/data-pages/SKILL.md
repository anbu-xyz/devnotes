---
name: data-pages
description: Find, read, run, create and change SQL data pages in a running devnotes app through its API, then verify the result. Use for questions about data in devnotes, or requests for a new or changed query page.
---

# Data pages in devnotes

A data page is a markdown page with `data` blocks: named SQL queries with their results. Only pages
with `agent: true` in the front matter are visible to you. Work through the API only; do not edit page
files, even if you can reach them. The running app serves this guide at `GET /api/v1/skill`.

## 1. Find the app

The running app writes `~/.devnotes/servers/<port>.json`:

```json
{"url": "https://localhost:8443", "port": 8443, "certificate": "C:\\...\\tls\\localtls.crt",
 "docsDirectory": "...", "pid": 1234, "startedAt": "2026-01-01T09:00:00Z"}
```

- A crash can leave a file behind. Use only an entry whose `<url>/v3/api-docs` answers.
- Several answer: pick the one whose `docsDirectory` the user means, or ask.
- None: ask the user to start the app. Do not guess a port or start it yourself.
- Trust the certificate in `certificate`; never turn verification off. There is no login.

```bash
cat ~/.devnotes/servers/*.json
curl -s --cacert "$CERT" "$URL/v3/api-docs"      # Windows curl also needs --ssl-no-revoke
```

In WSL the files are under `/mnt/c/Users/<windows-user>/.devnotes`, and `localhost` reaches a Windows
app only with mirrored networking. Otherwise call `curl.exe`, with the certificate's Windows path.

Send JSON bodies from a file (`--data-binary @body.json -H 'Content-Type: application/json'`), which
avoids quoting mistakes. `/v3/api-docs` is the full reference.

## 2. Look before writing

| Call | Use |
|---|---|
| `GET /api/v1/data-pages?q=words&tag=t` | Pages and their block names. Reuse a query that already answers |
| `GET /api/v1/data-pages/markdown?path=p.md` | The whole page with saved results. Runs nothing |
| `POST /api/v1/data-pages/markdown` `{"path": "p.md", "refresh": "missing"}` | Runs `data` queries and `GET` REST calls first; `all` reruns them |
| `GET /api/v1/data-pages/page?path=p.md` | Source, and each block's datasource, query and parameters |

Check the fetch time of saved results. Refresh when the user needs current data. A REST `GET` can
have effects on the far side, so ask before refreshing a page with REST blocks you do not know.

## 3. Run a query with your own values

```json
POST /api/v1/data-pages/results
{"path": "trades/open.md", "block": "open-trades", "parameters": {"status": "CLOSED"}, "refresh": true}
```

The page is not changed. `rows` holds values, `display` the text the page shows.

A block can format a column by name under `column-formats`: `number-format: "#,##0.00"`,
`template: "{value} ({other_column})"`, `link: "https://host/item?id={value}"` or
`format: json-pretty`.

## 4. Find tables and columns

Do not guess names.

| Call | Gives |
|---|---|
| `GET /api/v1/database/schema-pages` | Documented schemas and their tables |
| `GET /api/v1/database/schema-pages/{name}?table=t` | Columns, keys, descriptions and value meanings |
| `GET /api/v1/database/datasources` | Configured datasources |
| `GET /api/v1/database/datasources/{datasource}/schemas` | Its schemas |

Creating a schema page needs a name, datasource and schema from the user.

## 5. Write

Create a page (the path must not exist):

```json
POST /api/v1/data-pages
{"path": "trades/open.md", "title": "Open trades", "description": "Trades not yet settled",
 "tags": ["trades"],
 "blocks": [{"name": "open-trades", "heading": "By desk", "datasource": "trades-uat",
             "query": "SELECT desk, amount FROM trades WHERE status = :status",
             "parameters": {"status": {"value": "OPEN", "type": "string"}}}]}
```

Add a block to the end of a page:

```json
POST /api/v1/data-pages/blocks
{"path": "trades/open.md",
 "block": {"name": "desk-count", "datasource": "trades-uat", "query": "SELECT COUNT(*) AS desks FROM desk"}}
```

Change a block. Send only what changes; `parameters` replaces all of them:

```json
PATCH /api/v1/data-pages/blocks
{"path": "trades/open.md", "block": "open-trades", "query": "SELECT desk FROM trades WHERE status = :status"}
```

Rules:

- One `SELECT` or `WITH`, on a read-only datasource, with `:name` for each parameter.
- Every parameter needs a default, and the query must run, or nothing is saved.
- Block names are letters, digits, `_` and `-`, starting with a letter; not `block-N`.
- **Ask the user before changing a query they wrote.** A block's name and heading cannot be changed,
  and the API cannot delete blocks or pages.

## 6. When a call fails

Errors are `{"error": "..."}`. Read the message; do not retry unchanged.

| Status | Meaning | Do |
|---|---|---|
| 400 | Unknown, missing or ill-typed parameter, or not a single select | Correct the request |
| 404 | No such block, or no page with `agent: true` at that path | Search again. Only the user opts a page in |
| 409 | Name taken, file exists, or the page is open in the editor | Pick another, or ask the user to close it |
| 422 | Block unusable, or datasource unknown or not read only | Tell the user; do not change datasource settings |
| 423 | The datasource password is locked | Ask the user to enter the encryption key in the app |
| 502 | The database refused the query or was unreachable | Fix the SQL, or report the connection |

## 7. Verify, at the end of every task

1. `GET .../page`: the block is there once, with the intended datasource, query and defaults.
2. `POST .../results` with `"refresh": true` for each block you wrote or relied on: check the column
   names, that the row count is plausible (none may mean a wrong filter), and `truncated`.
3. `GET .../markdown`: no error notes and no "not yet run" for those blocks.
4. Tell the user what you checked and give the link, `<url>/markdown?filename=<path>`, with the path
   URL-encoded. Say plainly what you could not check.

A query that runs is not proof that it answers the question: compare a few rows with what was asked.
