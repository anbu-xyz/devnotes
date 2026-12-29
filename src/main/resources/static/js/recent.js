// Replaces the list of recently changed pages, shown from the last scan, with a fresh one.
(async () => {
    const status = document.getElementById('recent-status');
    const list = document.getElementById('recent-changed');
    const link = fileName => '/markdown?filename=' + encodeURIComponent(fileName).replaceAll('%2F', '/');
    const element = (tag, text) => {
        const node = document.createElement(tag);
        node.textContent = text;
        return node;
    };

    try {
        const response = await fetch('/recent?json=true');
        if (!response.ok) {
            throw new Error(response.statusText);
        }
        const items = (await response.json()).results.map(result => {
            const item = element('div', '');
            item.className = 'search-result-item';
            const anchor = element('a', result.fileName);
            anchor.href = link(result.fileName);
            item.append(anchor, ' ', element('span', result.howLongAgo));
            return item;
        });
        list.replaceChildren(...(items.length ? items : [element('p', 'No pages found')]));
        status.remove();
    } catch (error) {
        status.textContent = 'Could not check for changes. This list may be out of date.';
    }
})();
