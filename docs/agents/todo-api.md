# Todo API

A REST API over the todo items in `Todo.md` (docs folder), meant for agents and scripts. The OpenAPI
document is at `/v3/api-docs` and lists only `/api/**` (`springdoc.paths-to-match`).

| Call | Does |
|---|---|
| `GET /api/v1/todos?status=` | List items; `status` is optional |
| `GET /api/v1/todos/{id}` | Read one item |
| `POST /api/v1/todos` | Add an item at the top; `summary` required, `status`, `due`, `description` optional |
| `PATCH /api/v1/todos/{id}` | Change the fields sent; `null` or `""` clears `status`, `due` or `description` |
| `DELETE /api/v1/todos/{id}` | Remove an item |

The client has to trust `tls/localtls.crt`: see [SSL Certificate config](../../README.md#ssl-certificate-config)
for the commands that create it and make Windows, curl, Linux and Node.js trust it.

```bash
# run from the project folder; on Windows, curl may also need --ssl-no-revoke
CA=tls/localtls.crt
curl --cacert $CA https://localhost:8443/v3/api-docs
curl --cacert $CA https://localhost:8443/api/v1/todos?status=in-progress
curl --cacert $CA -H 'Content-Type: application/json' -d '{"summary":"Renew certificate","due":"2027-01-31"}' https://localhost:8443/api/v1/todos
curl --cacert $CA -X PATCH -H 'Content-Type: application/json' -d '{"status":"completed"}' https://localhost:8443/api/v1/todos/ID
curl --cacert $CA -X DELETE https://localhost:8443/api/v1/todos/ID
```

## API Explorer

`/tools/api` (`ApiExplorerController`, `static/js/api-explorer.js`) is Swagger UI from the
`org.webjars:swagger-ui` jar over `/v3/api-docs`, for the whole `/api/**`. It confirms every non-`GET` call except
the reading `POST`s listed in the script: add new reading `POST`s there. The version is in `pom.xml` and the
controller.

## Behaviour

- Items include `completed`, the date they were completed; it cannot be set. Items are deleted 60 days after it
  (see [todo blocks](todo-blocks.md#completion-dates-and-deletion)).
- Only the first ` ```todo ` block of `Todo.md` whose fences start their lines is used. A missing file
  or block is created by the first `POST`. The `## Fleeting` list is not part of the API.
- The block is re-written as YAML, as the page buttons do: comments and unknown keys inside it are lost.
- `id`: items added through the API store one. Other items have one derived from summary and created
  date, which is stored on the item's first change through the API. Renaming such an item in the page
  before that changes its id.
- An item without `status` counts as `not-started` when filtering.
- Errors are `{"error": "..."}`: 400 invalid input, 404 unknown id, 409 `Todo.md` is open in the
  editor (changes only), 422 the block cannot be parsed. Requests Spring rejects itself, such as
  malformed JSON, use Spring's error format.
- An open `Todo.md` page must be reloaded before its buttons work on the changed block.
- Like the rest of the app there is no login: the loopback binding, `IpWhitelistFilter` and
  `LocalOriginFilter` keep it to this machine.

## Key files

| File | Role |
|---|---|
| `controller/TodoApiController.java` | Endpoints and OpenAPI descriptions |
| `service/TodoService.java` | All reading and writing of todo blocks, shared with `TodoStatusController`; ids |
| `OpenApiConfiguration.java` | Title and description of the OpenAPI document |
| `test/.../TodoServiceSpec.groovy`, `test/.../api/TodoApiSpec.groovy` | Service rules; HTTP API and OpenAPI document |
