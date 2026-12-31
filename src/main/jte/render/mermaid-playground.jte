@param String initialContent
<!DOCTYPE html>
<html lang="en">
<head>
    <link rel="stylesheet" type="text/css" href="/css/render.css">
    <link rel="stylesheet" href="/generated/css/prism-tomorrow.min.css">
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>Mermaid playground</title>
    <link rel="stylesheet" type="text/css" href="/css/mermaid-playground.css">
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
                <span id="saveStatus" aria-live="polite"></span>
                <label style="display:flex;align-items:center;gap:0.3rem;font-size:0.82rem;">
                    Theme:
                    <select id="themeSelect" style="font-size:0.82rem;padding:0.15rem 0.35rem;border-radius:3px;">
                        <option value="default">Default</option>
                        <option value="dark">Dark</option>
                        <option value="neutral">Neutral</option>
                        <option value="forest">Forest</option>
                        <option value="base">Base</option>
                    </select>
                </label>
                <button id="renderBtn">Render</button>
                <button id="fullscreenBtn" class="secondary">FullScreen</button>
                <button id="resetBtn" class="secondary">Reset</button>
            </div>
        </div>
        <div id="saveAsRow">
            <input type="text" id="saveAsInput" placeholder="Relative path, e.g. diagrams/my-chart.mmd" aria-label="Save path" />
            <button id="saveAsConfirmBtn">Save here</button>
            <button id="saveAsCancelBtn" class="secondary">Cancel</button>
        </div>
        <textarea id="editor" aria-label="Mermaid editor">${initialContent}</textarea>
        <div class="error" id="error" role="status" aria-live="polite" style="display:none"></div>
    </div>

    <div class="panel" id="right">
        <div class="header">
            <div class="title">Preview</div>
            <div class="controls">
                <button id="downloadBtn" class="secondary">Download SVG</button>
            </div>
        </div>
        <div id="preview" aria-live="polite"></div>
    </div>
</div>

<link rel="stylesheet" href="/css/mermaid-zoom.css">
<script src="/js/mermaid-zoom.js"></script>
<script src="/generated/js/mermaid.min.js" charset="utf-8"></script>
<script>
    // mermaid is available as a global from mermaid.min.js

    const MERMAID_THEME_KEY = 'mermaidTheme';
    const defaultTheme = 'dark';
    const themeSelect = document.getElementById('themeSelect');

    function applyTheme(theme) {
        mermaid.initialize({ startOnLoad: false, layout: 'dagre', look: 'classic', theme });
        themeSelect.value = theme;
    }

    const initialTheme = localStorage.getItem(MERMAID_THEME_KEY) || defaultTheme;
    applyTheme(initialTheme);

    themeSelect.addEventListener('change', () => {
        const theme = themeSelect.value;
        localStorage.setItem(MERMAID_THEME_KEY, theme);
        applyTheme(theme);
        renderMermaid(editor.value);
    });

    const editor = document.getElementById('editor');
    const preview = document.getElementById('preview');
    const errorBox = document.getElementById('error');
    const renderBtn = document.getElementById('renderBtn');
    const resetBtn = document.getElementById('resetBtn');
    const downloadBtn = document.getElementById('downloadBtn');
    const fullscreenBtn = document.getElementById('fullscreenBtn');
    const saveStatus = document.getElementById('saveStatus');
    const saveBtn = document.getElementById('saveBtn');
    const saveAsBtn = document.getElementById('saveAsBtn');
    const saveAsRow = document.getElementById('saveAsRow');
    const saveAsInput = document.getElementById('saveAsInput');
    const saveAsConfirmBtn = document.getElementById('saveAsConfirmBtn');
    const saveAsCancelBtn = document.getElementById('saveAsCancelBtn');

    // Debounce helper
    function debounce(fn, wait) {
        let t;
        return function(...args) {
            clearTimeout(t);
            t = setTimeout(() => fn.apply(this, args), wait);
        };
    }

    // ----- Autosave -----
    function showSaveStatus(msg, isError = false) {
        saveStatus.textContent = msg;
        saveStatus.className = isError ? 'error' : '';
        saveStatus.style.opacity = '1';
        clearTimeout(saveStatus._fadeTimer);
        saveStatus._fadeTimer = setTimeout(() => { saveStatus.style.opacity = '0'; }, 2000);
    }

    const debouncedSave = debounce(async (text) => {
        try {
            const res = await fetch('/mermaid-playground/autosave', {
                method: 'POST',
                headers: { 'Content-Type': 'text/plain' },
                body: text
            });
            showSaveStatus(res.ok ? 'Saved' : 'Save failed', !res.ok);
        } catch (e) {
            showSaveStatus('Save failed', true);
        }
    }, 800);

    // ----- Explicit save-to-path -----
    const SAVE_PATH_KEY = 'mermaidPlaygroundSavePath';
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
            const res = await fetch('/mermaid-playground/save?savePath=' + encodeURIComponent(path), {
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

    function showError(msg) {
        if (!msg) {
            errorBox.style.display = 'none';
            errorBox.textContent = '';
            return;
        }
        errorBox.style.display = 'block';
        errorBox.textContent = msg;
    }

    async function renderMermaid(source) {
        // Clear previous error
        showError(null);
        // Put raw mermaid code into a wrapper div that mermaid can find
        preview.innerHTML = '<div class="mermaid">' + source + '</div>';
        try {
            // mermaid.run will find .mermaid elements inside the preview and render them
            await mermaid.run({ querySelector: '#preview .mermaid' });
        } catch (err) {
            // If mermaid throws, show the error and keep the raw text
            showError(err && err.str ? (err.str + '\n' + (err.message || '')) : (err && err.message) || String(err));
        }
    }

    const debouncedRender = debounce(() => renderMermaid(editor.value), 300);

    // Live render on input
    editor.addEventListener('input', () => {
        debouncedRender();
        debouncedSave(editor.value);
    });

    // Manual render
    renderBtn.addEventListener('click', () => renderMermaid(editor.value));

    // Reset to sample content
    resetBtn.addEventListener('click', () => {
        editor.value = `graph TD\n    A[Client] --> B[Load Balancer]\n    B --> C[Server 1]\n    B --> D[Server 2]\n\n    click A "https://example.com" "Go to example"`;
        renderMermaid(editor.value);
        debouncedSave(editor.value);
    });

    // Download the current SVG if available
    downloadBtn.addEventListener('click', () => {
        const svg = preview.querySelector('svg');
        if (!svg) return alert('No SVG available to download');
        const serializer = new XMLSerializer();
        const svgStr = serializer.serializeToString(MermaidZoom.cleanCopy(svg));
        const blob = new Blob([svgStr], { type: 'image/svg+xml;charset=utf-8' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'mermaid-diagram.svg';
        document.body.appendChild(a);
        a.click();
        a.remove();
        URL.revokeObjectURL(url);
    });

    // ----- Fullscreen modal helpers -----
    let _fsModal = null;
    function ensureFsModal() {
        if (_fsModal) return _fsModal;
        const wrapper = document.createElement('div');
        wrapper.id = 'fsModal';
        wrapper.innerHTML = `
            <div class="fs-overlay" role="dialog" aria-modal="true" aria-label="Mermaid full screen preview">
                <div class="fs-content">
                    <button class="fs-close" aria-label="Close full screen">&times;</button>
                    <div class="fs-body"></div>
                </div>
            </div>`;
        document.body.appendChild(wrapper);
        const overlay = wrapper.querySelector('.fs-overlay');
        const closeBtn = wrapper.querySelector('.fs-close');
        const body = wrapper.querySelector('.fs-body');

        overlay.addEventListener('click', (e) => { if (e.target === overlay) closeFsModal(); });
        closeBtn.addEventListener('click', closeFsModal);
        document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeFsModal(); });

        _fsModal = { wrapper, overlay, body };
        return _fsModal;
    }

    function openFsModalWithSvg(svg) {
        const { overlay, body } = ensureFsModal();
        body.innerHTML = '';
        const clone = MermaidZoom.cleanCopy(svg);
        clone.style.maxWidth = '100%';
        clone.style.maxHeight = '100%';
        clone.style.display = 'block';
        clone.style.margin = '0 auto';
        const diagram = document.createElement('div');
        diagram.className = 'mermaid';
        diagram.appendChild(clone);
        body.appendChild(diagram);
        overlay.classList.add('open');
    }

    function closeFsModal() {
        const modal = document.getElementById('fsModal');
        if (!modal) return;
        const overlay = modal.querySelector('.fs-overlay');
        if (overlay) overlay.classList.remove('open');
        // remove after a short delay to allow transition
        setTimeout(() => { const m = document.getElementById('fsModal'); if (m) m.remove(); _fsModal = null; }, 200);
    }

    // Fullscreen button logic: ensure diagram is rendered then open modal
    if (fullscreenBtn) {
        fullscreenBtn.addEventListener('click', async () => {
            await renderMermaid(editor.value);
            const svg = preview.querySelector('svg');
            if (!svg) return alert('No SVG available to show full screen');
            openFsModalWithSvg(svg);
        });
    }

    // Initial render
    renderMermaid(editor.value);
</script>
</body>
</html>

