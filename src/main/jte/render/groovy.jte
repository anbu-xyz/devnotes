@param String groovyCodeContent
@param String title

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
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

<script src="/js/prism-highlight.js"></script>

<script src="/js/groovy-output.js"></script>

</body>
</html>