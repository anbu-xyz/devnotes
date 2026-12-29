// Each button rewrites one link, after showing the old and new text.
document.addEventListener('click', async event => {
    const button = event.target.closest('button[data-action]');
    if (!button) {
        return;
    }
    const row = button.closest('tr');
    const body = new URLSearchParams({
        page: row.dataset.page,
        start: row.dataset.start,
        version: row.dataset.version,
        action: button.dataset.action,
        target: button.dataset.target || row.querySelector('input')?.value || ''
    });
    const send = async step => {
        const response = await fetch('/tools/link-audit/' + step, {method: 'POST', body});
        if (!response.ok) {
            throw new Error(await response.text());
        }
        return response.json();
    };
    try {
        const change = await send('preview');
        if (!window.confirm(`Change ${row.dataset.page}?\n\nFrom: ${change.before}\nTo:   ${change.after}`)) {
            return;
        }
        await send('apply');
        // the other links of this page have moved
        window.location.reload();
    } catch (error) {
        window.alert(error.message);
    }
});
