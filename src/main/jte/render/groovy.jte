@param String groovyCodeContent
@param String title

<!DOCTYPE html>
<html lang="en">
<head>
    <link rel="stylesheet" type="text/css" href="/css/render.css">
    <link rel="stylesheet" href="/generated/css/prism-tomorrow.min.css">

    <script src="/generated/js/prism-bundle.js"></script>

    <title>${title}</title>
    <link rel="stylesheet" type="text/css" href="/css/groovy-output.css">
</head>
<body class="p-8">
<h1>${title}</h1>

<button id="playgroundBtn" data-filename="${title}">Playground</button>

<pre><code class="language-groovy">$unsafe{groovyCodeContent}</code></pre>

<script>Prism.highlightAll();</script>

<script>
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
</script>

</body>
</html>