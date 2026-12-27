// Draws .excalidraw-block elements read only. The large bundle is loaded only when a page has one.
(function () {
    let bundle;

    function loadBundle() {
        if (!bundle) {
            window.EXCALIDRAW_ASSET_PATH = '/generated/excalidraw/';
            const css = document.createElement('link');
            css.rel = 'stylesheet';
            css.href = '/generated/js/excalidraw.css';
            document.head.appendChild(css);
            bundle = new Promise((resolve, reject) => {
                const script = document.createElement('script');
                script.src = '/generated/js/excalidraw.js';
                script.onload = () => resolve(window.DevnotesExcalidraw);
                script.onerror = () => reject(new Error('Could not load Excalidraw'));
                document.head.appendChild(script);
            });
        }
        return bundle;
    }

    async function edit(block) {
        if (block.dataset.file) {
            window.location.href = '/excalidraw-playground?file=' + encodeURIComponent(block.dataset.file);
            return;
        }
        // an inline scene is opened as a copy, so it has no file to save back to
        const response = await fetch('/excalidraw-playground/autosave', {
            method: 'POST',
            headers: { 'Content-Type': 'text/plain' },
            body: block.dataset.scene
        });
        if (!response.ok) return alert('Could not open the drawing');
        localStorage.removeItem('excalidrawPlaygroundSavePath');
        window.location.href = '/excalidraw-playground';
    }

    async function draw(block) {
        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'excalidraw-edit';
        button.textContent = 'Edit';
        button.addEventListener('click', () => edit(block));
        try {
            const svg = await (await loadBundle()).renderSvg(block.dataset.scene);
            svg.style.maxWidth = '100%';
            svg.style.height = 'auto';
            block.replaceChildren(button, document.createElement('br'), svg);
        } catch (e) {
            block.textContent = 'Could not draw: ' + e.message;
        }
    }

    function drawAll() {
        document.querySelectorAll('.excalidraw-block:not([data-drawn])').forEach(block => {
            block.dataset.drawn = 'true';
            draw(block);
        });
    }

    // pages load their content after the document, so watch for blocks being added
    new MutationObserver(drawAll).observe(document.documentElement, { childList: true, subtree: true });
    drawAll();
})();
