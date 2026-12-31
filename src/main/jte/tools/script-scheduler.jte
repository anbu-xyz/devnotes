@import java.util.List
@import java.util.Map
@import uk.anbu.devnotes.types.ScriptSchedule

@param List<ScriptSchedule> schedules
@param Map<String, String> lastRanMap
@param Map<String, String> nextRunMap

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Groovy Script Scheduler</title>
    <link rel="stylesheet" type="text/css" href="/generated/css/font-awesome.min.css">
    <link rel="stylesheet" type="text/css" href="/css/style.css">
    <link rel="stylesheet" type="text/css" href="/css/script-scheduler.css">
    <script src="/generated/js/htmx.min.js"></script>
</head>
<body>
<div class="container">
    <div class="scheduler-page-header">
        <h1>Groovy Script Scheduler</h1>
        <button type="button" id="open-add-dialog-btn" class="btn-blue-glow">
            <i class="fas fa-plus"></i> Add Schedule
        </button>
    </div>

    <!-- Existing schedules -->
    <div class="existing-schedules">
        <h2>Existing Schedules</h2>
        <div id="empty-message">
            @template.tools.empty-schedule-message(schedules = schedules)
        </div>
        <div id="schedules-list">
            @for(ScriptSchedule schedule : schedules)
                @template.tools.schedule-item(schedule = schedule, lastRan = lastRanMap.getOrDefault(schedule.id(), "Never"), nextRun = nextRunMap.getOrDefault(schedule.id(), "Unknown"))
            @endfor
        </div>
    </div>
</div>

<!-- Add schedule dialog -->
<dialog id="add-schedule-dialog" class="add-schedule-dialog">
    <div class="logs-dialog-header">
        <h3><i class="fas fa-plus"></i> Add New Schedule</h3>
        <button type="button" id="add-dialog-close" class="logs-dialog-close-btn" title="Close">&times;</button>
    </div>
    <div class="add-schedule-dialog-body">
        <form id="add-schedule-form"
              hx-post="/scheduler/add"
              hx-target="#schedules-list"
              hx-swap="beforeend">
            <div class="form-group">
                <label for="cronExpression">Cron Expression:</label>
                <input type="text" id="cronExpression" name="cronExpression" required
                       placeholder="*/5 * * * * ?" class="form-input">
                <small>Example: "0 0 12 * * ?" (runs at 12 PM daily)</small>
            </div>
            <div class="form-group">
                <label for="scriptFile">Script File:</label>
                <input type="text" id="scriptFile" name="scriptFile" required
                       class="form-input"
                       placeholder="scripts/your-script.groovy">
            </div>
            <div class="add-schedule-dialog-actions">
                <button type="submit" class="btn-blue-glow">
                    <i class="fas fa-calendar-plus"></i> Schedule Script
                </button>
                <button type="button" id="add-dialog-cancel" class="btn-blue-glow">
                    Cancel
                </button>
            </div>
        </form>
    </div>
</dialog>

<!-- Edit schedule dialog -->
<dialog id="edit-schedule-dialog" class="add-schedule-dialog">
    <div class="logs-dialog-header">
        <h3><i class="fas fa-edit"></i> Edit Schedule</h3>
        <button type="button" id="edit-dialog-close" class="logs-dialog-close-btn" title="Close">&times;</button>
    </div>
    <div class="add-schedule-dialog-body">
        <form id="edit-schedule-form">
            <div class="form-group">
                <label for="editCronExpression">Cron Expression:</label>
                <input type="text" id="editCronExpression" name="cronExpression" required
                       class="form-input"
                       placeholder="*/5 * * * * ?">
                <small>Example: "0 0 12 * * ?" (runs at 12 PM daily)</small>
            </div>
            <div class="form-group">
                <label for="editScriptFile">Script File:</label>
                <input type="text" id="editScriptFile" name="scriptFile" required
                       class="form-input"
                       placeholder="scripts/your-script.groovy">
            </div>
            <div class="add-schedule-dialog-actions">
                <button type="submit" class="btn-blue-glow">
                    <i class="fas fa-save"></i> Save Changes
                </button>
                <button type="button" id="edit-dialog-cancel" class="btn-blue-glow">
                    Cancel
                </button>
            </div>
        </form>
    </div>
</dialog>

<!-- Logs viewer dialog -->
<dialog id="logs-dialog" class="logs-dialog">
    <div class="logs-dialog-header">
        <h3><i class="fas fa-file-alt"></i> Logs: <span id="logs-dialog-script"></span></h3>
        <div class="logs-dialog-header-actions">
            <button type="button" id="logs-clear-btn" class="btn-blue-glow">
                <i class="fas fa-trash"></i> Clear All Logs
            </button>
            <button type="button" id="logs-dialog-close" class="logs-dialog-close-btn" title="Close">&times;</button>
        </div>
    </div>
    <div class="logs-dialog-body">
        <div class="logs-list-panel" id="logs-list-panel">
            <div class="logs-empty">Select a schedule to view logs.</div>
        </div>
        <div class="logs-content-panel" id="logs-content-panel">
            <div class="logs-empty">Select a log entry to view its content.</div>
        </div>
    </div>
</dialog>

<script src="/js/script-scheduler.js"></script>

</body>
</html>

