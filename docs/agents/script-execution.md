# Groovy Script Scheduling and Execution

## Groovy Script Scheduler (`ScriptSchedulerService` / `ScriptSchedulerController`)

The scheduler UI at `GET /scheduler` allows cron-based execution of Groovy scripts stored anywhere
under `docsDirectory`.  Schedules are persisted to `<docsDirectory>/config/cron.yaml`.

**Schedule record (`ScriptSchedule`):**

| Field | Type | Description |
|---|---|---|
| `id` | `String` | UUID assigned at creation |
| `cronExpression` | `String` | Quartz cron expression (6 or 7 fields, e.g. `0 0 12 * * ?`) |
| `scriptFile` | `String` | Path to the `.groovy` file relative to `docsDirectory` |

**UI features:**

| Feature | Description |
|---|---|
| **Add** | Opens a dialog; cron expression + script file path required; closes and appends the new row on success |
| **Edit** | Pre-fills the same dialog with existing values; replaces the Quartz trigger in-place and swaps the row via HTMX `outerHTML` |
| **Execute Now** | Runs the script synchronously; shows a spinner; opens the logs dialog with the fresh output when complete |
| **Delete** | Removes the schedule from YAML and cancels the Quartz trigger |
| **Next run** | Computed from the cron expression via `org.quartz.CronExpression.getNextValidTimeAfter`; shown inline next to the cron expression as a muted hint; updates immediately after an Edit |
| **Last ran** | The timestamp of the most recent log file for that script, shown as a clickable link; clicking opens the logs dialog; shows "Never" as plain text when no logs exist |
| **Logs dialog** | Two-panel split: list of past runs on the left (newest first), log content on the right; newest entry is auto-selected; **Clear All Logs** button deletes all log files for that schedule after a confirmation prompt |

**Log file capture:**

Every execution writes a log file to `<docsDirectory>/config/groovy-script-logs/` named:

```
<scriptBaseName>_<yyyy-MM-dd_HH-mm-ss>.log
```

where `scriptBaseName` is the script filename with non-alphanumeric characters replaced by `_`.

Log file format:

```
Script  : /absolute/path/to/script.groovy
Executed: 2026-04-12 10:30:00
Trigger : Scheduled        ← "Manual" when triggered via Execute Now
--- STDOUT ---
<captured output>
--- STDERR ---
<captured errors / exceptions>
```

Both `System.out`/`System.err` and the Groovy `Binding` `out`/`err` properties are redirected,
so both `println` and `System.out.println` are captured.  Execution is serialised with
`synchronized (GroovyScriptJob.class)` to prevent overlapping captures when a manual trigger
coincides with a scheduled one.  Script exceptions are written to STDERR rather than propagated,
so a log file is always produced.

The `groovy-script-logs/` directory is automatically added to `<docsDirectory>/config/.gitignore`
before the first run.

**REST API:**

| Method | Path | Description |
|---|---|---|
| `GET` | `/scheduler` | Full scheduler page |
| `POST` | `/scheduler/add` | Add schedule; returns `schedule-item.jte` HTML fragment |
| `POST` | `/scheduler/edit/{id}` | Update cron/scriptFile; returns updated fragment (`outerHTML` swap) |
| `DELETE` | `/scheduler/delete/{id}` | Delete schedule from YAML and Quartz |
| `POST` | `/scheduler/execute/{id}` | Execute immediately; returns `{"displayName":"2026-04-12 10:30:00"}` |
| `GET` | `/scheduler/logs?scheduleId=` | List log entries; returns `List<LogEntry>` JSON (newest first) |
| `DELETE` | `/scheduler/logs?scheduleId=` | Delete all log files for a schedule |
| `GET` | `/scheduler/log-content?scheduleId=&logFile=` | Return plain-text content of one log file |
| `GET` | `/scheduler/last-ran?scheduleId=` | Return `{"lastRan":"..."}` |
| `GET` | `/scheduler/empty-message` | HTMX fragment: "No scripts scheduled yet" |

**Key files:**

| File | Role |
|---|---|
| `service/ScriptSchedulerService.java` | Load/save `cron.yaml`; start/stop Quartz; `updateSchedule`, `executeNow` (with capture logic), `getLastRanDisplay`, `getNextRunDisplay`, `listLogs`, `readLogContent`, `clearLogs` |
| `scheduled/GroovyScriptJob.java` | Quartz `Job`; captures stdout/stderr; writes log with `Trigger : Scheduled` |
| `controller/ScriptSchedulerController.java` | All HTTP endpoints; renders `schedule-item.jte` fragments |
| `types/ScriptSchedule.java` | Record `(id, cronExpression, scriptFile)` |
| `types/LogEntry.java` | Record `(fileName, displayName)` returned as JSON for the logs list |
| `jte/tools/script-scheduler.jte` | Full page: header with Add button; schedule list; add / edit / logs dialogs; all client JS (`openLogsDialog`, `executeScheduleNow`, `updateLastRanLink`, `resetLastRanToNever`, …) |
| `jte/tools/schedule-item.jte` | Single schedule row fragment: cron + next-run hint; Execute Now / Edit / Delete buttons; Last ran link |
| `jte/tools/empty-schedule-message.jte` | HTMX fragment for empty state |
| `static/css/script-scheduler.css` | All scheduler styles including add/edit dialog and logs dialog |

---

## Groovy Script Execution from Directory Listing (`GroovyFileExecuteController`)

`.groovy` files in the directory listing have an extra **Execute** option in their hover
context menu (rendered before the standard Rename / Make a Copy / Delete items).  Clicking it
opens a `<dialog id="groovy-exec-dialog">` that lets the user run the script immediately and
inspect the captured output without leaving the page.

**Dialog flow:**

1. Dialog opens showing the script filename and **Run** / **Close** buttons.
2. User clicks **Run** → button shows a spinning "Running…" state while the browser POSTs to
   `POST /groovy/execute-file`.
3. When the response arrives the results section is revealed with two labelled `<pre>` blocks:
   - **STDOUT** – normal output captured from `System.out` / `println`.
   - **STDERR** – error output / exception stack traces captured from `System.err`.
   - If either stream produced no output the block shows `(empty)` in muted italic text.
4. Button becomes **Run Again** so the script can be re-executed without closing the dialog.
5. **Close** dismisses the dialog.

**Server-side execution (`POST /groovy/execute-file`):**

| Parameter | Required | Description |
|---|---|---|
| `path` | yes | Directory path relative to `docsDirectory` (sanitised by `FileUtil.cleanDirectoryName`) |
| `name` | yes | Script filename within that directory |

- Path-traversal guard: `FileUtil.cleanDirectoryName` strips `..` segments from `path`;
  `normalize()` + `startsWith(docsRoot)` rejects any `name` that would escape the docs root.
- The script is executed with a `GroovyShell` + `Binding`, with `System.out` and `System.err`
  redirected to in-memory `ByteArrayOutputStream` buffers.
- Execution is serialised with `synchronized (GroovyScriptJob.class)` to prevent overlapping
  stdout/stderr captures when a scheduled run coincides with a manual one.
- Script exceptions are written to the STDERR buffer rather than propagated, so a valid
  `{stdout, stderr}` JSON response is always returned.
- Returns `200 OK` with `ExecuteResult(stdout, stderr)` JSON on success; `404` when the file
  does not exist; `400` on path-traversal; `500` on unexpected server error.

**Key files:**

| File | Role |
|---|---|
| `controller/GroovyFileExecuteController.java` | `POST /groovy/execute-file`; `ExecuteResult(stdout, stderr)` record |
| `jte/directory-listing.jte` | **Execute** button in `.entry-actions` (`.groovy` files only); `<dialog id="groovy-exec-dialog">` with results section |
| `static/js/directory-listing.js` | `executeGroovyScript(name)` - opens dialog; `groovy-exec-run-btn` handler - POSTs, shows spinner, populates results; `setExecOutput` helper - shows `(empty)` placeholder when stream is blank |
| `static/css/directory-listing.css` | `#groovy-exec-dialog`, `.groovy-exec-output`, `.groovy-exec-output-empty` (muted italic), `.groovy-exec-stderr-output` (red), `.groovy-exec-buttons` |
| `test/.../GroovyFileExecuteControllerSpec.groovy` | 8 Spock feature methods (stdout capture, stderr on exception, both streams, 404 on missing file, path traversal via `name`, subdirectory, silent script) |


---

## What scripts are given (`scripting/ScriptEnvironment`)

Every `GroovyShell` is made by `ScriptEnvironment`, which binds `globalConfig`
(`scripting/GlobalConfig`). Add new ways of running a script through it, not with `new GroovyShell()`.
Scheduled jobs get it through the `JobDataMap` entry `scripts`.

`GlobalConfig` reads `ConfigService` on each call, never returns a password (`DatasourceInfo`, URL
masking) and opens connections with `DatasourceConnections`. On read-only datasources the connection
is wrapped to refuse `commit`, `setAutoCommit(true)` and `setReadOnly(false)`. See the README for the
script-facing members.
