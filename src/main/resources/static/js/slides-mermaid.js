// mermaid is available as a global from mermaid.min.js
mermaid.initialize({ startOnLoad: false, layout: 'dagre', look: 'classic', theme: 'dark' });
window.mermaid = mermaid;
// Signal that mermaid is ready so slides-viewer.jte can render diagrams
// even when the HTMX fragment loads before this module finishes.
window.dispatchEvent(new CustomEvent('mermaidReady'));
