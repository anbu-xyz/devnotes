@param String swaggerUi

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>API Explorer</title>
    <link rel="stylesheet" href="${swaggerUi}/swagger-ui.css">
    <style>
        body { margin: 0; background: #fff; }
        .explorer-back { display: inline-block; margin: 12px 20px 0; font-family: sans-serif; color: #3b4151; }
    </style>
    <script defer src="${swaggerUi}/swagger-ui-bundle.js"></script>
    <script defer src="/js/api-explorer.js"></script>
</head>
<body>
<a href="/tools" class="explorer-back">&larr; Tools</a>
<div id="api-explorer"></div>
</body>
</html>
