# Todo Blocks

Todo blocks use a YAML mini-language inside a `` ```todo `` fence to render a colour-coded task
list.  Each item has a required `summary` and `created` date; `due`, `status`, and `description` are
optional.

```yaml
thresholds:              # all fields optional; defaults: green=7, amber=14, red=30
  age:
    green:  7            # days open - green/amber boundary
    amber: 14            # days open - amber/red boundary
    red:   30            # days open - red/overdue boundary
  due-in:
    green: 30            # days left - amber/green boundary  (default 30)
    amber: 14            # days left - red/amber boundary    (default 14)
    red:    7            # days left - overdue/red boundary  (default 7)
items:
  - summary: Fix login bug
    created: 2026-03-01
    due: 2026-04-01
    status: in-progress
    description: |
      See ticket #1234. Steps to reproduce...
  - summary: Update docs
    created: 2026-03-20
    status: not-started
```

The table has four columns: **Summary / Open (days) / Due in / Description**.

- **Open (days)** - days since `created` (positive integer, or `-` if absent).
- **Due in** - days until `due` (positive = remaining, negative = overdue, `-` if absent).

**Colour coding** - both age and due-in are evaluated independently for every item; the
**highest criticality** of the two determines the row colour.  `color-mode` is no longer required
(old blocks that still contain it are silently accepted).

**Age threshold semantics:**
`daysOld < green` → green · `< amber` → amber · `< red` → red · `≥ red` → overdue.

**Due-in threshold semantics:**
`daysLeft > green` → green · `> amber` → amber · `> red` → red · `≤ red` (incl. negative) → overdue.
Default due-in thresholds: `green=30, amber=14, red=7` - the mirror image of the age defaults so
that field names are self-consistent: `green` always labels the boundary at which the *green* colour
starts.

**Criticality ranking:** `todo-overdue` > `todo-red` > `todo-amber` > `todo-green`.

Items without `created` default to green for the age dimension; items without `due` default to
green for the due-in dimension.

The optional `description` field is rendered as **CommonMark HTML** inline in the table cell
(same pipeline as flash-card question/answer fields).

`TodoBlockTranslator` is stateless and has no Spring dependencies - it is instantiated inline in
`CodeBlockTransformer`, consistent with `MermaidBlockTranslator`.

**Interactive controls rendered by every widget:**

| Control | Trigger | Endpoint | Behaviour |
|---|---|---|---|
| **→ (next-state button)** | Click arrow on left of item | `POST /todo/advance-status` | Advances item status through `(none)→not-started→in-progress→completed→not-started`; persists YAML; returns re-rendered widget |
| **Filter checkboxes** | Change checkbox | `POST /todo/save-filters` | Shows/hides items by status; persists visibility flags to YAML; returns new `data-todo-id` hash |
| **+ Add button** | Click in filter bar | `POST /todo/add-item` | Opens a `<dialog>` for summary (required), status, optional due date, optional markdown description; new item is **prepended** at top; `created` set to today; persists YAML; returns re-rendered widget |
| **✎ (edit button)** | Click pencil on right of item | `POST /todo/edit-item` | Opens the same `<dialog>` pre-filled with the item's current values; saves changes in place (preserving `created`); persists YAML; returns re-rendered widget |

**`POST /todo/add-item` request body:**

| Field | Required | Description |
|---|---|---|
| `markdownFile` | yes | Relative path of the markdown file |
| `todoId` | yes | `data-todo-id` hash of the target widget |
| `summary` | yes | Plain text task summary |
| `status` | no | `not-started` (default) / `in-progress` / `completed` |
| `due` | no | ISO date string `yyyy-MM-dd` |
| `description` | no | CommonMark markdown |

**`POST /todo/edit-item` request body:**

| Field | Required | Description |
|---|---|---|
| `markdownFile` | yes | Relative path of the markdown file |
| `todoId` | yes | `data-todo-id` hash of the target widget |
| `itemIndex` | yes | Zero-based index of the item to update |
| `summary` | yes | Plain text task summary |
| `status` | no | `not-started` / `in-progress` / `completed`; absent clears the field |
| `due` | no | ISO date string `yyyy-MM-dd`; absent clears the field |
| `description` | no | CommonMark markdown; absent clears the field |

The `created` date of the edited item is always preserved unchanged.

**Item data encoding:** each rendered `todo-item` div carries a `data-item` attribute containing a JSON object with `summary`, `status`, `due`, and `description` fields (HTML-attribute-encoded). JavaScript reads `el.dataset.item` and calls `JSON.parse` to pre-fill the edit dialog.

**Key files:**

| File | Role |
|---|---|
| `mdtransform/block/TodoConfig.java` | Jackson POJO: top-level config, `ThresholdConfig` (age `ThresholdValues` + due-in `DueInThresholdValues`), `TodoItem`, `TodoStatus` enum (`not-started` / `in-progress` / `completed`) |
| `service/TodoService.java` | Reads and writes todo blocks for the page buttons and the [todo API](todo-api.md) |
| `mdtransform/block/TodoBlockTranslator.java` | Translates YAML fence → `HtmlBlock`; `computeRowClass`, `computeOpenDays`, `computeDueIn`, `renderDescriptionMarkdown`, `statusLabel`, `nextStatusLabel`, `makeFilterLabel`, `toItemJson`; advance btn on left, edit btn on right; renders `+ Add` button in filter bar |
| `controller/TodoStatusController.java` | `POST /todo/advance-status` - status cycle; `POST /todo/save-filters` - persist filter state; `POST /todo/add-item` - prepend new item, set `created=today`, persist, return widget HTML; `POST /todo/edit-item` - update item in-place, preserve `created`, persist, return widget HTML |
| `markdown/TodoCreatedDateFiller.java` | Scans all `` ```todo `` fences in a markdown string; injects `created: <today>` into every item that lacks a `created:` field; called by `MarkdownController.saveMarkdown` |
| `static/css/style.css` | `.todo-widget`, `.todo-filters`, `.todo-filter-label`, `.todo-add-btn`, `.todo-block`, `.todo-green/amber/red/overdue`, `.todo-completed`, `.todo-status-badge`, `.todo-status-not-started/in-progress/completed`, `.todo-item-header`, `.todo-next-state-btn`, `.todo-edit-btn`, `.todo-error`; `dialog#todo-item-dialog` and `.todo-add-dialog-*` classes |
| `static/js/markdown.js` | `setupTodoBlockControls`, `applyTodoFilters`, `setupTodoStatusHandler`, `setupTodoItemDialogHandler` (creates shared `<dialog>` used for both add and edit; delegates `.todo-add-btn` and `.todo-edit-btn` clicks; POSTs to `/todo/add-item` or `/todo/edit-item` based on `dlg.dataset.mode`; swaps widget) |
| `test/.../TodoBlockTranslatorSpec.groovy` | 84 Spock feature methods (dual-threshold colouring, highest-criticality selection, Open(days)/Due-in columns, markdown descriptions, status badges, widget structure, filter bar, next-state button, edit button) |
| `test/.../TodoStatusControllerSpec.groovy` | 41 Spock feature methods (status transitions, multi-item update, file persistence, save-filters, 404/400 error cases, add-item: prepend order, created date, due/description/status fields, hash update; edit-item: summary/status/due/description update, created preservation, multi-item targeting, hash update) |
| `test/.../TodoCreatedDateFillerSpec.groovy` | 17 Spock feature methods (fence detection, per-item injection, CRLF preservation, nested-key false-positive guard) |

## Completion dates and deletion

Items with status `completed` carry `completed: yyyy-MM-dd` (`TodoItem.dateCompletion`, applied whenever
`TodoService` writes a block; `markdown/TodoCompletion` does it line by line when the editor saves). The daily
`scheduled/TodoCleanupTask` → `service/TodoCleanupService` deletes items completed 60 or more days ago from every
page. It changes only the affected items' lines, dates items completed outside the app, skips pages open in the
editor, and leaves a block it cannot safely change, with a warning. Specs: `TodoCompletionSpec`,
`TodoCleanupServiceSpec`.
