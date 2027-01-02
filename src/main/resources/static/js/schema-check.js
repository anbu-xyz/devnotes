// "Check all tables": compares every database-metadata block on the page with a datasource picked once per type
function setupSchemaCheckAll() {
    const viewer = document.getElementById('markdownViewer');
    const blocks = [...viewer.querySelectorAll('.database-metadata-block')];
    if (blocks.length < 2 || viewer.querySelector('.db-meta-check-all')) {
        return;
    }
    const element = (tag, className, text) => {
        const created = document.createElement(tag);
        created.className = className;
        created.textContent = text || '';
        return created;
    };
    const bar = element('div', 'db-meta-check-all');
    const start = element('button', 'db-meta-check-btn', 'Check all tables ▶');
    const choices = element('span', 'db-meta-check-all-choices');
    const summary = element('div', 'db-meta-check-all-summary');
    start.type = 'button';
    bar.append(start, choices, summary);
    const heading = viewer.querySelector(':scope > .fm-metadata') || viewer.querySelector(':scope > h1');
    heading ? heading.after(bar) : viewer.prepend(bar);

    const datasourceOf = block => block.querySelector('input[name="datasource"]')?.value;

    // `targets` maps a block's datasource to the one to compare with
    async function run(targets) {
        const counts = {match: 0, differ: 0, missing: 0, error: 0};
        for (const [index, block] of blocks.entries()) {
            summary.textContent = `Checking ${index + 1} of ${blocks.length}…`;
            const datasource = datasourceOf(block);
            let status = 'error';
            if (datasource) {
                const output = block.querySelector(':scope > .db-meta-diff-result');
                output.textContent = '';
                await htmx.ajax('POST', '/database-metadata/check', {
                    target: output,
                    swap: 'innerHTML',
                    values: {
                        datasource,
                        target: targets.get(datasource),
                        yamlContent: block.querySelector('input[name="yamlContent"]').value
                    }
                });
                status = output.querySelector('[data-status]')?.dataset.status || 'error';
            }
            counts[status]++;
        }
        summary.textContent = `${counts.match} match, ${counts.differ} differ, `
            + `${counts.missing} missing, ${counts.error} could not be checked`;
    }

    async function withoutDoubleClicks(button, work) {
        button.disabled = true;
        try {
            await work();
        } catch (e) {
            summary.textContent = 'The check failed: ' + e.message;
        } finally {
            button.disabled = false;
        }
    }

    start.onclick = () => withoutDoubleClicks(start, async () => {
        const datasources = [...new Set(blocks.map(datasourceOf).filter(Boolean))];
        choices.textContent = '';
        summary.textContent = '';
        let found = [];
        if (datasources.length) {
            const query = new URLSearchParams(datasources.map(name => ['datasource', name]));
            const response = await fetch('/database-metadata/targets?' + query);
            if (!response.ok) {
                throw new Error(response.statusText);
            }
            found = await response.json();
        }
        const targets = new Map(found.map(choice => [choice.datasource, choice.datasource]));
        const toPick = found.filter(choice => choice.targets.length > 1);
        if (!toPick.length) {
            return run(targets);
        }
        const selects = new Map();
        for (const choice of toPick) {
            const type = choice.type.toLowerCase();
            if (selects.has(type)) {
                continue;
            }
            const select = element('select', 'db-meta-check-all-select');
            select.setAttribute('aria-label', `Datasource for type ${choice.type}`);
            select.add(new Option(`Choose a '${choice.type}' datasource…`, ''));
            choice.targets.forEach(t => select.add(new Option(t.schema ? `${t.name} (${t.schema})` : t.name, t.name)));
            selects.set(type, select);
        }
        const compare = element('button', 'db-meta-check-btn', 'Compare');
        compare.type = 'button';
        compare.disabled = true;
        selects.forEach(select => select.onchange = () => compare.disabled = [...selects.values()].some(s => !s.value));
        compare.onclick = () => withoutDoubleClicks(compare, () => {
            toPick.forEach(choice => targets.set(choice.datasource, selects.get(choice.type.toLowerCase()).value));
            return run(targets);
        });
        choices.append(...selects.values(), compare);
    });
}
