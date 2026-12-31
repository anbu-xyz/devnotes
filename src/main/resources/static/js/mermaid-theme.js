// mermaid is available as a global from mermaid.min.js

const MERMAID_THEME_KEY = 'mermaidTheme';
const defaultTheme = 'dark';

function applyTheme(theme) {
    mermaid.initialize({ startOnLoad: false, layout: 'dagre', look: 'classic', theme });
    window.mermaid = mermaid;
    window._mermaidTheme = theme;
}

window.setMermaidTheme = function(theme) {
    localStorage.setItem(MERMAID_THEME_KEY, theme);
    applyTheme(theme);
    document.querySelectorAll('.mermaid[data-source]').forEach(el => {
        el.textContent = el.dataset.source;
        el.removeAttribute('data-processed');
    });
    window.mermaid.run({ querySelector: '.mermaid' });
    document.querySelectorAll('.mermaid-theme-picker').forEach(sel => { sel.value = theme; });
};

applyTheme(localStorage.getItem(MERMAID_THEME_KEY) || defaultTheme);
