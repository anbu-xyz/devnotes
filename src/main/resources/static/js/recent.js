// Replaces the list of recently changed files, shown from the last scan, with a fresh one.
(async () => {
    const status = document.getElementById('recent-status');
    const list = document.getElementById('recent-results');
    const link = fileName => '/markdown?filename=' + encodeURIComponent(fileName).replaceAll('%2F', '/');
    const element = (tag, text) => {
        const node = document.createElement(tag);
        node.textContent = text;
        return node;
    };

    try {
        const response = await fetch('/recent?json=true');
        // not found means there is no markdown file at all
        if (!response.ok && response.status !== 404) {
            throw new Error(response.statusText);
        }
        const results = response.ok ? (await response.json()).results : [];
        if (results.length === 1) {
            location.replace(link(results[0].fileName));
            return;
        }
        const items = results.map(result => {
            const item = element('div', '');
            item.className = 'search-result-item';
            const anchor = element('a', result.fileName);
            anchor.href = link(result.fileName);
            item.append(anchor, ' ', element('span', result.howLongAgo));
            return item;
        });
        const summary = element('p', results.length ? results.length + ' results found.' : 'No results found');
        list.replaceChildren(summary, ...items);
        status.remove();
    } catch (error) {
        status.textContent = 'Could not check for changes. This list may be out of date.';
    }
})();
