// Puts zoom buttons on every rendered Mermaid diagram, and lets an oversized one be dragged.
(function () {
    const MIN = 0.25, MAX = 4, STEP = 0.25, DRAG_THRESHOLD = 4;
    // zoom and scroll position by the diagram's place in the page, so they survive a re-render
    const views = [];

    function viewOf(diagram) {
        if (diagram.closest('#fsModal')) return { zoom: 1, left: 0, top: 0 };
        const index = [...document.querySelectorAll('.mermaid')]
            .filter(el => !el.closest('#fsModal'))
            .indexOf(diagram);
        return views[index] || (views[index] = { zoom: 1, left: 0, top: 0 });
    }

    function restoreStyle(svg) {
        if (svg.dataset.mzStyle === undefined) return;
        svg.setAttribute('style', svg.dataset.mzStyle);
        delete svg.dataset.mzStyle;
    }

    // the diagram as Mermaid drew it, for downloading or showing elsewhere
    function cleanCopy(svg) {
        const copy = svg.cloneNode(true);
        restoreStyle(copy);
        delete copy.dataset.mz;
        return copy;
    }

    // size of the drawing itself, without the blank space around it in a larger box
    function drawnSize(svg) {
        const box = svg.getBoundingClientRect();
        const viewBox = svg.viewBox.baseVal;
        if (!viewBox || !viewBox.width || !viewBox.height) return box;
        const scale = Math.min(box.width / viewBox.width, box.height / viewBox.height);
        return { width: viewBox.width * scale, height: viewBox.height * scale };
    }

    function markDraggable(scroll) {
        scroll.classList.toggle('mz-draggable',
            scroll.scrollWidth > scroll.clientWidth || scroll.scrollHeight > scroll.clientHeight);
    }

    function apply(frame) {
        const diagram = frame.querySelector('.mermaid');
        const svg = diagram && diagram.querySelector('svg');
        if (!svg) return;
        const scroll = frame.querySelector('.mz-scroll');
        const view = frame.mzView;
        const { left, top } = view;
        // a printed page shows the whole diagram, whatever the zoom on screen
        const zoom = document.documentElement.classList.contains('printing') ? 1 : view.zoom;

        // measure at 100% every time, as the space available may have changed
        restoreStyle(svg);
        diagram.classList.remove('mz-zoomed');
        if (zoom !== 1) {
            const size = drawnSize(svg);
            if (size.width > 0) {
                svg.dataset.mzStyle = svg.getAttribute('style') || '';
                diagram.classList.add('mz-zoomed');
                svg.style.width = size.width * zoom + 'px';
                svg.style.height = size.height * zoom + 'px';
                svg.style.maxWidth = 'none';
                svg.style.maxHeight = 'none';
            }
        }
        scroll.scrollLeft = left;
        scroll.scrollTop = top;
        frame.querySelector('.mz-out').disabled = view.zoom <= MIN;
        frame.querySelector('.mz-in').disabled = view.zoom >= MAX;
        markDraggable(scroll);
    }

    function zoomBy(frame, step) {
        const scroll = frame.querySelector('.mz-scroll');
        const view = frame.mzView;
        // keep what is in the middle of the view in the middle
        const x = (scroll.scrollLeft + scroll.clientWidth / 2) / scroll.scrollWidth;
        const y = (scroll.scrollTop + scroll.clientHeight / 2) / scroll.scrollHeight;
        view.zoom = Math.min(MAX, Math.max(MIN, view.zoom + step));
        apply(frame);
        scroll.scrollLeft = x * scroll.scrollWidth - scroll.clientWidth / 2;
        scroll.scrollTop = y * scroll.scrollHeight - scroll.clientHeight / 2;
        view.left = scroll.scrollLeft;
        view.top = scroll.scrollTop;
    }

    function button(className, label, text, onClick) {
        const element = document.createElement('button');
        element.type = 'button';
        element.className = className;
        element.title = label;
        element.setAttribute('aria-label', label);
        element.textContent = text;
        // without this a focused button would also take the keys that change slides
        element.addEventListener('mousedown', event => event.preventDefault());
        element.addEventListener('click', onClick);
        return element;
    }

    function enableDragging(scroll) {
        let start = null;
        let dragged = false;

        scroll.addEventListener('pointerdown', event => {
            dragged = false;
            const box = scroll.getBoundingClientRect();
            const onScrollbar = event.clientX - box.left > scroll.clientWidth
                || event.clientY - box.top > scroll.clientHeight;
            if (event.pointerType !== 'mouse' || event.button !== 0 || onScrollbar
                    || !scroll.classList.contains('mz-draggable')) return;
            event.preventDefault();
            start = { x: event.clientX, y: event.clientY, left: scroll.scrollLeft, top: scroll.scrollTop };
        });
        scroll.addEventListener('pointermove', event => {
            if (!start) return;
            const dx = event.clientX - start.x;
            const dy = event.clientY - start.y;
            if (!dragged) {
                if (Math.hypot(dx, dy) < DRAG_THRESHOLD) return;
                dragged = true;
                scroll.setPointerCapture(event.pointerId);
                scroll.classList.add('mz-dragging');
            }
            scroll.scrollLeft = start.left - dx;
            scroll.scrollTop = start.top - dy;
        });
        const stop = () => {
            start = null;
            scroll.classList.remove('mz-dragging');
        };
        scroll.addEventListener('pointerup', stop);
        scroll.addEventListener('pointercancel', stop);
        scroll.addEventListener('dragstart', event => event.preventDefault());
        // a drag that ends over a link must not follow it
        scroll.addEventListener('click', event => {
            if (!dragged) return;
            dragged = false;
            event.preventDefault();
            event.stopPropagation();
        }, true);
    }

    function wrap(diagram) {
        const frame = document.createElement('div');
        frame.className = 'mz-frame';
        frame.mzView = viewOf(diagram);

        const buttons = document.createElement('div');
        buttons.className = 'mz-buttons';
        buttons.append(
            button('mz-out', 'Zoom out', '\u2212', () => zoomBy(frame, -STEP)),
            button('mz-in', 'Zoom in', '+', () => zoomBy(frame, STEP)));

        const scroll = document.createElement('div');
        scroll.className = 'mz-scroll';
        diagram.before(frame);
        scroll.append(diagram);
        frame.append(buttons, scroll);

        scroll.addEventListener('scroll', () => {
            frame.mzView.left = scroll.scrollLeft;
            frame.mzView.top = scroll.scrollTop;
        });
        enableDragging(scroll);

        let width = scroll.clientWidth;
        new ResizeObserver(() => {
            if (scroll.clientWidth !== width) {
                width = scroll.clientWidth;
                apply(frame);
            }
            markDraggable(scroll);
        }).observe(scroll);
        return frame;
    }

    function update() {
        const drawn = document.querySelectorAll('.mermaid > svg:not([data-mz])');
        // Mermaid 13 puts on its drawings the class that marks a diagram block here
        drawn.forEach(svg => svg.classList.remove('mermaid'));
        drawn.forEach(svg => {
            svg.dataset.mz = 'true';
            const diagram = svg.parentElement;
            apply(diagram.closest('.mz-frame') || wrap(diagram));
        });
    }

    const refresh = () => document.querySelectorAll('.mz-frame').forEach(apply);

    window.MermaidZoom = { cleanCopy, refresh };
    // diagrams are drawn after the page loads, and drawn again on edits and theme changes
    new MutationObserver(update).observe(document.documentElement, { childList: true, subtree: true });
    update();
})();
