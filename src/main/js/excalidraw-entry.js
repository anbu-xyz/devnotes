// Bundled into static/generated/js/excalidraw.js, exposes window.DevnotesExcalidraw
import React from 'react';
import { createRoot } from 'react-dom/client';
import { Excalidraw, exportToSvg, restore, serializeAsJSON } from '@excalidraw/excalidraw';
import '@excalidraw/excalidraw/index.css';

// dark unless light has been chosen from the editor's menu
const THEME_KEY = 'excalidrawTheme';
const theme = () => localStorage.getItem(THEME_KEY) || 'dark';

/** Parses scene JSON, filling in defaults. Elements without a size are dropped. */
function parse(text) {
    const data = JSON.parse(text);
    if (!data || !Array.isArray(data.elements)) {
        throw new Error('Not an Excalidraw scene: "elements" is missing');
    }
    return restore(data, null, null);
}

async function renderSvg(text) {
    const { elements, appState, files } = parse(text);
    return exportToSvg({
        elements: elements.filter(e => !e.isDeleted),
        appState: { ...appState, exportBackground: true, exportWithDarkMode: theme() === 'dark' },
        files,
    });
}

/** Shows the editor in {@code element}; onChange receives the scene as JSON. */
function mountEditor(element, text, onChange) {
    const scene = text ? parse(text) : null;
    const initialData = { ...scene, appState: { ...scene?.appState, theme: theme() }, scrollToContent: true };
    let api;
    const root = createRoot(element);
    root.render(React.createElement(Excalidraw, {
        initialData,
        autoFocus: true,
        excalidrawAPI: value => { api = value; },
        onChange: (elements, appState, files) => {
            localStorage.setItem(THEME_KEY, appState.theme);
            onChange(serializeAsJSON(elements, appState, files, 'local'));
        },
    }));
    return {
        load(next) {
            const scene = parse(next);
            api.addFiles(Object.values(scene.files || {}));
            api.updateScene({ elements: scene.elements });
            api.scrollToContent();
        },
        clear: () => api.resetScene(),
    };
}

window.DevnotesExcalidraw = { renderSvg, mountEditor };
