const source = document.querySelector('pre code').textContent;
const filename = document.getElementById('playgroundBtn').dataset.filename;

document.getElementById('playgroundBtn').addEventListener('click', async () => {
    try {
        await fetch('/groovy-playground/autosave', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ script: source, renderMode: 'text' })
        });
    } catch (e) { /* navigate anyway */ }
    localStorage.setItem('groovyPlaygroundSavePath', filename);
    window.location.href = '/groovy-playground';
});
