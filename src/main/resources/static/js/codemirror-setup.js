import { basicSetup, EditorView, markdown, yaml, oneDark } from '/generated/js/codemirror-bundle.js';

window.initCodeMirrorEditor = function(mountId, initialContent) {
    const mountEl = document.getElementById(mountId);
    if (!mountEl) return;
    if (window.editorView) {
        window.editorView.destroy();
        window.editorView = null;
    }
    window.editorView = new EditorView({
        doc: initialContent || '',
        extensions: [
            basicSetup,
            markdown(),
            oneDark,
            EditorView.lineWrapping,
        ],
        parent: mountEl,
    });
};
window._cm6ready = true;
window.dispatchEvent(new Event('cm6ready'));

// Block-editor CM6 factory (separate from the main page editor)
window._blockEditorView = null;
window.initBlockEditorCM = function(mountEl, content, lang) {
    if (window._blockEditorView) {
        window._blockEditorView.destroy();
        window._blockEditorView = null;
    }
    const extensions = [basicSetup, oneDark, EditorView.lineWrapping];
    if (lang === 'yaml') extensions.push(yaml());
    // 'plain' → no language extension; just basicSetup
    window._blockEditorView = new EditorView({
        doc: content || '',
        extensions,
        parent: mountEl,
    });
    return window._blockEditorView;
};
