// Prints a slide deck as one page per slide, for "Save as PDF" in the browser's print dialog.
window.SlidesPrint = (function () {
    const WAIT_LIMIT = 10000;
    const root = document.documentElement;

    function diagramsDrawn() {
        const mermaid = [...document.querySelectorAll('.slide div.mermaid')]
            .every(el => el.querySelector('svg'));
        const excalidraw = [...document.querySelectorAll('.slide .excalidraw-block')]
            .every(el => el.querySelector('svg') || el.textContent.startsWith('Could not'));
        return mermaid && excalidraw;
    }

    // waits for diagrams, images and fonts; gives up after a while so a broken one cannot block printing
    async function ready() {
        const deadline = Date.now() + WAIT_LIMIT;
        const settled = () => diagramsDrawn() && [...document.images].every(image => image.complete);
        while (!settled() && Date.now() < deadline) {
            await new Promise(resolve => setTimeout(resolve, 100));
        }
        await document.fonts.ready;
    }

    function redrawZoomedDiagrams() {
        if (window.MermaidZoom) window.MermaidZoom.refresh();
    }

    // shrinks a slide's content until it fits on its page
    function fit(slide) {
        const content = slide.querySelector('.slide-content');
        if (!content) return;
        const style = getComputedStyle(slide);
        const height = slide.clientHeight - parseFloat(style.paddingTop) - parseFloat(style.paddingBottom);
        const width = slide.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
        let zoom = 1;
        // shrinking also changes how text wraps, so measure again until it fits
        for (let attempt = 0; attempt < 5; attempt++) {
            const box = content.getBoundingClientRect();
            const neededHeight = Math.max(box.height, content.scrollHeight * zoom);
            const neededWidth = Math.max(box.width, content.scrollWidth * zoom);
            const factor = Math.min(height / neededHeight, width / neededWidth);
            if (factor >= 1) return;
            zoom *= factor * 0.99;
            content.style.zoom = zoom;
        }
    }

    function restore() {
        if (!root.classList.contains('printing')) return;
        root.classList.remove('printing');
        document.querySelectorAll('.slide-content').forEach(content => content.style.zoom = '');
        redrawZoomedDiagrams();
    }

    // lays the slides out as pages; safe to call twice
    function prepare() {
        restore();
        root.classList.add('printing');
        redrawZoomedDiagrams();
        document.querySelectorAll('.slide').forEach(fit);
    }

    async function print() {
        await ready();
        window.print();
    }

    window.addEventListener('beforeprint', prepare);
    window.addEventListener('afterprint', restore);

    return { ready: ready, prepare: prepare, restore: restore, print: print };
})();
