// The Groovy and JavaScript playgrounds. The page says which it is with data-playground on <body>.
const playgrounds = {
    groovy: {
        defaultMode: 'csv-table-with-header',
        autoRun: true, // on load, on reset and while typing
        script: `def output = "N, N squared\\n"
for (int i = 0; i < 10; i++) {
    output += i + "," + (i * i) + "\\n"
}
output`
    },
    javascript: {
        defaultMode: 'text',
        autoRun: false,
        script: `for (let i = 0; i < 10; i++) {
    console.log(i, i * i);
}
`
    }
};
const name = document.body.dataset.playground;
const playground = playgrounds[name];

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

const RENDER_MODE_KEY = name + 'PlaygroundRenderMode';
const SAVE_PATH_KEY = name + 'PlaygroundSavePath';

// ----- Restore render mode from localStorage -----
const storedMode = localStorage.getItem(RENDER_MODE_KEY);
const serverMode = document.body.dataset.renderMode;
const effectiveMode = storedMode || serverMode || playground.defaultMode;
renderMode.value = effectiveMode;

renderMode.addEventListener('change', () => {
    localStorage.setItem(RENDER_MODE_KEY, renderMode.value);
    if (playground.autoRun) debouncedRun();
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
        const res = await fetch('/' + name + '-playground/autosave', {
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
        const res = await fetch('/' + name + '-playground/execute', {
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
    if (playground.autoRun) debouncedRun();
    debouncedAutosave();
});

editor.addEventListener('keydown', (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') {
        e.preventDefault();
        if (!runBtn.disabled) runScript();
    }
});

runBtn.addEventListener('click', runScript);

// ----- Reset -----
resetBtn.addEventListener('click', () => {
    editor.value = playground.script;
    renderMode.value = playground.defaultMode;
    localStorage.setItem(RENDER_MODE_KEY, playground.defaultMode);
    if (playground.autoRun) runScript();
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
        const res = await fetch('/' + name + '-playground/save?savePath=' + encodeURIComponent(path), {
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
if (playground.autoRun) runScript();
