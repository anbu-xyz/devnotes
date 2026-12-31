<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <link rel="stylesheet" type="text/css" href="/css/style.css">
    <link rel="stylesheet" href="/generated/css/font-awesome.min.css">
    <script defer src="/js/base64.js"></script>
    <title>Base64</title>
</head>
<body class="p-8">
<h1><a href="/tools" class="btn-blue-glow"><i class="fas fa-arrow-left"></i></a> Base64</h1>

<div class="form-group">
    <label for="plainText">Text:</label>
    <textarea id="plainText" class="config-input" rows="10" spellcheck="false" autofocus></textarea>
    <label for="encodedText">Base64:</label>
    <textarea id="encodedText" class="config-input" rows="10" spellcheck="false"></textarea>
    <p id="base64-error" class="base64-error" role="status"></p>
</div>

</body>
</html>
