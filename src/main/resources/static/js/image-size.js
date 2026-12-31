// A ⋮ button on each image of a doc page that is not shown at its original size. Slides do not load this.
(() => {
    const prepared = new WeakSet();

    const element = (tag, className, text) => {
        const made = document.createElement(tag);
        made.className = className;
        if (text) made.textContent = text;
        return made;
    };

    function isResized(img) {
        // no natural size: not loaded, broken, or an SVG without one. No shown size: hidden.
        if (!img.naturalWidth || !img.clientWidth) return false;
        const style = getComputedStyle(img);
        const width = img.clientWidth - parseFloat(style.paddingLeft) - parseFloat(style.paddingRight);
        const height = img.clientHeight - parseFloat(style.paddingTop) - parseFloat(style.paddingBottom);
        return Math.abs(width - img.naturalWidth) > 1 || Math.abs(height - img.naturalHeight) > 1;
    }

    function prepare(img) {
        if (prepared.has(img)) return;
        prepared.add(img);

        // the button goes beside a link, not in it, so that clicking it does not follow the link
        const link = img.parentElement.closest('a');
        const target = link && link.children.length === 1 && !link.textContent.trim() ? link : img;
        const wrapper = element('span', 'sized-image');
        // a percentage is of the page, not of the wrapper
        const width = img.getAttribute('width');
        if (width && width.endsWith('%')) {
            wrapper.style.width = width;
            img.style.width = '100%';
        }
        target.replaceWith(wrapper);

        const controls = element('span', 'image-controls');
        controls.hidden = true;
        const button = element('button', 'image-more-btn', '\u22EE');
        button.type = 'button';
        button.setAttribute('aria-label', 'Image options');
        const menu = element('span', 'image-menu');
        menu.hidden = true;
        const view = element('button', 'image-view-original', 'View original size');
        view.type = 'button';
        menu.append(view);
        controls.append(button, menu);
        wrapper.append(target, controls);

        button.addEventListener('click', () => menu.hidden = !menu.hidden);
        view.addEventListener('click', () => {
            menu.hidden = true;
            showOriginal(img);
        });

        wrapper.addEventListener('mouseleave', () => menu.hidden = true);

        const update = () => controls.hidden = !isResized(img);
        img.addEventListener('load', update);
        new ResizeObserver(update).observe(img);
        update();
    }

    function showOriginal(img) {
        const dialog = element('dialog', 'image-original');
        const close = element('button', 'image-original-close', '\u00D7');
        close.type = 'button';
        close.setAttribute('aria-label', 'Close');
        const scroller = element('div', 'image-original-scroller');
        const full = element('img', '');
        full.src = img.currentSrc || img.src;
        full.alt = img.alt;
        full.width = img.naturalWidth;
        full.draggable = false;
        scroller.append(full);
        dialog.append(close, scroller);
        document.body.append(dialog);

        let from = null;
        let pressedOn = null;
        dialog.addEventListener('pointerdown', event => {
            pressedOn = event.target;
            if (event.target !== full || event.button !== 0) return;
            from = {x: event.clientX + scroller.scrollLeft, y: event.clientY + scroller.scrollTop};
            full.setPointerCapture(event.pointerId);
        });
        dialog.addEventListener('pointermove', event => {
            if (!from) return;
            scroller.scrollLeft = from.x - event.clientX;
            scroller.scrollTop = from.y - event.clientY;
        });
        const release = () => from = null;
        dialog.addEventListener('pointerup', release);
        dialog.addEventListener('pointercancel', release);
        // a drag that ends outside the image is not a click outside it
        dialog.addEventListener('click', event => {
            if (event.target !== full && pressedOn !== full) dialog.close();
        });
        // Esc closes a modal dialog by itself
        dialog.addEventListener('close', () => dialog.remove());
        dialog.showModal();
    }

    const prepareAll = () => document.querySelectorAll('#markdownViewer img').forEach(prepare);

    document.addEventListener('click', event => {
        const clicked = event.target.closest('.image-controls');
        document.querySelectorAll('.image-controls').forEach(controls => {
            if (controls !== clicked) controls.querySelector('.image-menu').hidden = true;
        });
    });
    // the page and parts of it, such as a refreshed block, arrive after loading
    new MutationObserver(prepareAll).observe(document.body, {childList: true, subtree: true});
    prepareAll();
})();
