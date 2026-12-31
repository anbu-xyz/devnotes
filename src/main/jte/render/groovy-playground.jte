@param String initialContent
@param String initialRenderMode
<!DOCTYPE html>
<html lang="en">
<head>
    <link rel="stylesheet" type="text/css" href="/css/render.css">
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>Groovy Playground</title>
    <link rel="stylesheet" type="text/css" href="/css/groovy-playground.css">
</head>
<body>
<div class="container">
    <div class="panel" id="left">
        <div class="header">
            <div class="controls">
                <button id="saveBtn" class="secondary" disabled title="No save location set - use Save as... first">Save</button>
                <button id="saveAsBtn" class="secondary">Save as...</button>
            </div>
            <div class="controls">
                <label class="mode-label" for="renderMode">Mode:</label>
                <select id="renderMode">
                    <option value="text">text</option>
                    <option value="html">html</option>
                    <option value="markup">markup</option>
                    <option value="code-block">code-block</option>
                    <option value="csv-table">csv-table</option>
                    <option value="csv-table-with-header">csv-table-with-header</option>
                </select>
            </div>
            <div class="controls">
                <span id="saveStatus" aria-live="polite"></span>
                <button id="runBtn">▶ Run</button>
                <button id="resetBtn" class="secondary">Reset</button>
            </div>
        </div>
        <div id="saveAsRow">
            <input type="text" id="saveAsInput" placeholder="Relative path, e.g. scripts/my-script.groovy" aria-label="Save path" />
            <button id="saveAsConfirmBtn">Save here</button>
            <button id="saveAsCancelBtn" class="secondary">Cancel</button>
        </div>
        <textarea id="editor" aria-label="Groovy editor" spellcheck="false">${initialContent}</textarea>
        <div class="error" id="error" role="status" aria-live="polite" style="display:none"></div>
    </div>

    <div class="panel" id="right">
        <div class="header">
            <div class="title">Output</div>
            <div class="controls">
                <span id="runStatus" aria-live="polite"></span>
            </div>
        </div>
        <div id="preview" aria-live="polite"></div>
        <div id="busy-overlay">Running...</div>
    </div>
</div>

<script>
    const editor = document.getElementById('editor');
    const preview = document.getElementById('preview');
    const errorBox = document.getElementById('error');
    const runBtn = document.getElementById('runBtn');
    const resetBtn = document.getElementById('resetBtn');
    const renderMode = document.getElementById('renderMode');
    const saveStatus = document.getElementById('saveStatus');
    const runStatus = document.getElementById('runStatus');
    const saveBtn = document.getElementById('saveBtn');
    const saveAsBtn = document.getElementById('saveAsBtn');
    const saveAsRow = document.getElementById('saveAsRow');
    const saveAsInput = document.getElementById('saveAsInput');
    const saveAsConfirmBtn = document.getElementById('saveAsConfirmBtn');
    const saveAsCancelBtn = document.getElementById('saveAsCancelBtn');
    const busyOverlay = document.getElementById('busy-overlay');

    const RENDER_MODE_KEY = 'groovyPlaygroundRenderMode';
    const SAVE_PATH_KEY = 'groovyPlaygroundSavePath';

    // ----- Restore render mode from localStorage -----
    const storedMode = localStorage.getItem(RENDER_MODE_KEY);
    const serverMode = '${initialRenderMode}';
    const effectiveMode = storedMode || serverMode || 'csv-table-with-header';
    renderMode.value = effectiveMode;

    renderMode.addEventListener('change', () => {
        localStorage.setItem(RENDER_MODE_KEY, renderMode.value);
        debouncedRun();
        debouncedAutosave();
    });

    // ----- Debounce helper -----
    function debounce(fn, wait) {
        let t;
        return function (...args) {
            clearTimeout(t);
            t = setTimeout(() => fn.apply(this, args), wait);
        };
    }

    // ----- Status helpers -----
    function showSaveStatus(msg, isError = false) {
        saveStatus.textContent = msg;
        saveStatus.className = isError ? 'error' : '';
        saveStatus.style.opacity = '1';
        clearTimeout(saveStatus._fadeTimer);
        saveStatus._fadeTimer = setTimeout(() => { saveStatus.style.opacity = '0'; }, 2000);
    }

    function showRunStatus(msg, isError = false) {
        runStatus.textContent = msg;
        runStatus.className = isError ? 'error' : '';
        runStatus.style.opacity = '1';
        clearTimeout(runStatus._fadeTimer);
        runStatus._fadeTimer = setTimeout(() => { runStatus.style.opacity = '0'; }, 3000);
    }

    function showError(msg) {
        if (!msg) {
            errorBox.style.display = 'none';
            errorBox.textContent = '';
        } else {
            errorBox.style.display = 'block';
            errorBox.textContent = msg;
        }
    }

    // ----- Autosave -----
    const debouncedAutosave = debounce(async () => {
        try {
            const res = await fetch('/groovy-playground/autosave', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ script: editor.value, renderMode: renderMode.value })
            });
            showSaveStatus(res.ok ? 'Autosaved' : 'Autosave failed', !res.ok);
        } catch (e) {
            showSaveStatus('Autosave failed', true);
        }
    }, 800);

    // ----- Execute -----
    async function runScript() {
        showError(null);
        busyOverlay.style.display = 'flex';
        runBtn.disabled = true;
        try {
            const res = await fetch('/groovy-playground/execute', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ script: editor.value, renderMode: renderMode.value })
            });
            const html = await res.text();
            preview.innerHTML = html;
            if (!res.ok) {
                showRunStatus('Error', true);
            }
        } catch (e) {
            showError('Request failed: ' + e.message);
            showRunStatus('Error', true);
        } finally {
            busyOverlay.style.display = 'none';
            runBtn.disabled = false;
        }
    }

    const debouncedRun = debounce(runScript, 800);

    editor.addEventListener('input', () => {
        debouncedRun();
        debouncedAutosave();
    });

    editor.addEventListener('keydown', (e) => {
        if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
            e.preventDefault();
            runScript();
        }
    });

    runBtn.addEventListener('click', runScript);

    // ----- Reset -----
    const DEFAULT_SCRIPT = `def output = "N, N squared\\n"
for (int i = 0; i < 10; i++) {
    output += i + "," + (i * i) + "\\n"
}
output`;

    resetBtn.addEventListener('click', () => {
        editor.value = DEFAULT_SCRIPT;
        renderMode.value = 'csv-table-with-header';
        localStorage.setItem(RENDER_MODE_KEY, 'csv-table-with-header');
        runScript();
        debouncedAutosave();
    });

    // ----- Save to path -----
    let currentSavePath = localStorage.getItem(SAVE_PATH_KEY) || null;

    function updateSaveButton() {
        saveBtn.disabled = !currentSavePath;
        saveBtn.title = currentSavePath
            ? 'Save to: ' + currentSavePath
            : 'No save location set - use Save as... first';
    }
    updateSaveButton();

    async function saveToPath(path) {
        try {
            const res = await fetch('/groovy-playground/save?savePath=' + encodeURIComponent(path), {
                method: 'POST',
                headers: { 'Content-Type': 'text/plain' },
                body: editor.value
            });
            if (res.ok) {
                currentSavePath = path;
                localStorage.setItem(SAVE_PATH_KEY, path);
                updateSaveButton();
                showSaveStatus('Saved to ' + path);
            } else {
                showSaveStatus('Save failed', true);
            }
        } catch (e) {
            showSaveStatus('Save failed', true);
        }
    }

    saveBtn.addEventListener('click', () => { if (currentSavePath) saveToPath(currentSavePath); });

    saveAsBtn.addEventListener('click', () => {
        saveAsInput.value = currentSavePath || '';
        saveAsRow.style.display = 'flex';
        saveAsInput.focus();
    });

    saveAsCancelBtn.addEventListener('click', () => { saveAsRow.style.display = 'none'; });

    saveAsConfirmBtn.addEventListener('click', () => {
        const path = saveAsInput.value.trim();
        if (!path) return;
        saveAsRow.style.display = 'none';
        saveToPath(path);
    });

    saveAsInput.addEventListener('keydown', (e) => {
        if (e.key === 'Enter') saveAsConfirmBtn.click();
        if (e.key === 'Escape') saveAsCancelBtn.click();
    });

    // ----- Initial run -----
    runScript();
</script>
</body>
</html>

