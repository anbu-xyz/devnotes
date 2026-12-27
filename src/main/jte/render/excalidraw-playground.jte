@param String initialContent
@param String savePath
@param String loadError
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>Excalidraw playground</title>
    <link rel="stylesheet" href="/generated/js/excalidraw.css">
    <style>
        html, body { height: 100%; margin: 0; }
        body { display: flex; flex-direction: column; font-family: system-ui, sans-serif; }
        .toolbar { display: flex; gap: 0.5rem; align-items: center; padding: 0.5rem; background: #0f1724; color: #e6edf3; }
        .toolbar button { background: #2563eb; color: white; border: none; padding: 0.4rem 0.65rem; border-radius: 4px; cursor: pointer; }
        .toolbar button:disabled { opacity: 0.4; cursor: not-allowed; }
        #saveAsRow { display: none; gap: 0.5rem; }
        #saveAsInput { width: 22rem; }
        #status.error { color: #fca5a5; }
        #editor { flex: 1; min-height: 0; }
    </style>
</head>
<body>
<div class="toolbar">
    <button id="saveBtn" disabled>Save</button>
    <button id="saveAsBtn">Save as...</button>
    <span id="saveAsRow">
        <input type="text" id="saveAsInput" placeholder="e.g. diagrams/flow.excalidraw" aria-label="Save path">
        <button id="saveAsConfirmBtn">Save here</button>
    </span>
    <button id="resetBtn">Reset</button>
    <button id="downloadBtn">Download SVG</button>
    <span id="status" aria-live="polite"></span>
</div>
<div id="editor"></div>
<textarea id="initialContent" hidden data-save-path="${savePath}" data-load-error="${loadError}" data-from-file="${String.valueOf(!savePath.isEmpty() || !loadError.isEmpty())}">${initialContent}</textarea>

<script>window.EXCALIDRAW_ASSET_PATH = '/generated/excalidraw/';</script>
<script src="/generated/js/excalidraw.js"></script>
<script>
    const SAVE_PATH_KEY = 'excalidrawPlaygroundSavePath';
    const source = document.getElementById('initialContent');
    const status = document.getElementById('status');
    const saveBtn = document.getElementById('saveBtn');
    const saveAsRow = document.getElementById('saveAsRow');
    const saveAsInput = document.getElementById('saveAsInput');

    // a drawing opened by name is saved back to it; otherwise the last save location is kept
    let savePath = source.dataset.fromFile === 'true' ? source.dataset.savePath : localStorage.getItem(SAVE_PATH_KEY) || '';
    let content = source.value;
    let baseline = null;
    let timer;

    function show(message, isError) {
        status.textContent = message;
        status.className = isError ? 'error' : '';
    }

    function setSavePath(path) {
        savePath = path;
        if (path) localStorage.setItem(SAVE_PATH_KEY, path);
        else localStorage.removeItem(SAVE_PATH_KEY);
        saveBtn.disabled = !path;
        saveBtn.title = path ? 'Save to ' + path : 'Use Save as... first';
    }

    async function post(url, body) {
        try {
            return (await fetch(url, { method: 'POST', headers: { 'Content-Type': 'text/plain' }, body })).ok;
        } catch (e) {
            return false;
        }
    }

    function changed(json) {
        content = json;
        if (baseline === null) baseline = json;
        if (json === baseline) return;
        baseline = json;
        clearTimeout(timer);
        timer = setTimeout(async () => {
            const ok = await post('/excalidraw-playground/autosave', json);
            show(ok ? 'Autosaved' : 'Autosave failed', !ok);
        }, 800);
    }

    async function saveTo(path) {
        const ok = await post('/excalidraw-playground/save?savePath=' + encodeURIComponent(path), content);
        if (ok) setSavePath(path);
        show(ok ? 'Saved to ' + path : 'Save failed', !ok);
    }

    let editor;
    try {
        editor = DevnotesExcalidraw.mountEditor(document.getElementById('editor'), source.value, changed);
    } catch (e) {
        show(e.message, true);
        editor = DevnotesExcalidraw.mountEditor(document.getElementById('editor'), '', changed);
        savePath = '';
    }
    setSavePath(savePath);
    if (source.dataset.loadError) show(source.dataset.loadError, true);

    saveBtn.addEventListener('click', () => saveTo(savePath));
    document.getElementById('saveAsBtn').addEventListener('click', () => {
        saveAsRow.style.display = 'inline-flex';
        saveAsInput.value = savePath;
        saveAsInput.focus();
    });
    document.getElementById('saveAsConfirmBtn').addEventListener('click', () => {
        let path = saveAsInput.value.trim();
        if (!path) return;
        if (!path.endsWith('.excalidraw')) path += '.excalidraw';
        saveAsRow.style.display = 'none';
        saveTo(path);
    });
    saveAsInput.addEventListener('keydown', e => {
        if (e.key === 'Enter') document.getElementById('saveAsConfirmBtn').click();
        if (e.key === 'Escape') saveAsRow.style.display = 'none';
    });
    document.getElementById('resetBtn').addEventListener('click', () => {
        if (!confirm('Clear the drawing?')) return;
        editor.clear();
        setSavePath('');   // so that Save cannot empty the previous file
    });
    document.getElementById('downloadBtn').addEventListener('click', async () => {
        const svg = await DevnotesExcalidraw.renderSvg(content);
        const url = URL.createObjectURL(new Blob([new XMLSerializer().serializeToString(svg)], { type: 'image/svg+xml' }));
        const link = document.createElement('a');
        link.href = url;
        link.download = 'drawing.svg';
        link.click();
        URL.revokeObjectURL(url);
    });
    // Ctrl+S saves to the docs folder instead of the editor's own file download
    window.addEventListener('keydown', e => {
        if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
            e.preventDefault();
            e.stopPropagation();
            if (savePath) saveTo(savePath);
            else document.getElementById('saveAsBtn').click();
        }
    }, true);
</script>
</body>
</html>
