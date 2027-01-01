@param String mermaidCodeContent
@param String title

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <link rel="stylesheet" type="text/css" href="/css/render.css">
    <link rel="stylesheet" href="/generated/css/prism-tomorrow.min.css">

    <script src="/generated/js/prism-bundle.js"></script>

    <title>${title}</title>
    <link rel="stylesheet" type="text/css" href="/css/mermaid-output.css">
</head>
<body class="p-8">
<h1>${title}</h1>

<button id="toggleBtn">Source</button>
<button id="playgroundBtn" data-filename="${title}">Playground</button>
<label style="display:inline-flex;align-items:center;gap:0.35rem;font-size:0.82rem;color:#6b7280;margin-left:0.4rem;">
    Theme:
    <select id="themeSelect" style="font-size:0.82rem;padding:0.15rem 0.35rem;border-radius:3px;">
        <option value="default">Default</option>
        <option value="dark">Dark</option>
        <option value="neutral">Neutral</option>
        <option value="forest">Forest</option>
        <option value="base">Base</option>
    </select>
</label>

<div id="sourceView">
    <pre><code class="language-mermaid">$unsafe{mermaidCodeContent}</code></pre>
</div>
<div id="diagramView">
    <div id="diagram"></div>
    <div id="renderError"></div>
</div>

<link rel="stylesheet" href="/css/mermaid-zoom.css">
<script src="/js/mermaid-zoom.js"></script>
<script src="/generated/js/mermaid.min.js" charset="utf-8"></script>
<script src="/js/mermaid-output.js"></script>

<script src="/js/prism-highlight.js"></script>

</body>
</html>