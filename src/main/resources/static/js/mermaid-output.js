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

const toggleBtn = document.getElementById('toggleBtn');
const sourceView = document.getElementById('sourceView');
const diagramView = document.getElementById('diagramView');
const diagram = document.getElementById('diagram');
const renderError = document.getElementById('renderError');
const source = document.querySelector('#sourceView code').textContent;
const playgroundBtn = document.getElementById('playgroundBtn');
const filename = playgroundBtn.dataset.filename;

let showingDiagram = true;
let rendered = false;

(async () => {
    diagram.innerHTML = '<div class="mermaid">' + source + '</div>';
    try {
        await mermaid.run({ querySelector: '#diagram .mermaid' });
        rendered = true;
    } catch (e) {
        renderError.textContent = e.str || e.message || String(e);
    }
})();

themeSelect.addEventListener('change', async () => {
    const theme = themeSelect.value;
    localStorage.setItem(MERMAID_THEME_KEY, theme);
    applyTheme(theme);
    renderError.textContent = '';
    diagram.innerHTML = '<div class="mermaid">' + source + '</div>';
    try {
        await mermaid.run({ querySelector: '#diagram .mermaid' });
    } catch (e) {
        renderError.textContent = e.str || e.message || String(e);
    }
});

toggleBtn.addEventListener('click', async () => {
    if (!showingDiagram) {
        sourceView.style.display = 'none';
        diagramView.style.display = 'block';
        toggleBtn.textContent = 'Source';
        showingDiagram = true;
    } else {
        diagramView.style.display = 'none';
        sourceView.style.display = 'block';
        toggleBtn.textContent = 'Render';
        showingDiagram = false;
    }
});

playgroundBtn.addEventListener('click', async () => {
    try {
        await fetch('/mermaid-playground/autosave', {
            method: 'POST',
            headers: { 'Content-Type': 'text/plain' },
            body: source
        });
    } catch (e) { /* navigate anyway */ }
    localStorage.setItem('mermaidPlaygroundSavePath', filename);
    window.location.href = '/mermaid-playground';
});
