@param String swaggerUi

<!DOCTYPE html>
<%-- dark-mode switches on the dark theme that comes with Swagger UI --%>
<html lang="en" class="dark-mode">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>API Explorer</title>
    <link rel="stylesheet" href="${swaggerUi}/swagger-ui.css">
    <style>
        body { margin: 0; }
        .explorer-back { display: inline-block; margin: 12px 20px 0; font-family: sans-serif; color: #e4e6e6; }
    </style>
    <script defer src="${swaggerUi}/swagger-ui-bundle.js"></script>
    <script defer src="/js/api-explorer.js"></script>
</head>
<body>
<a href="/tools" class="explorer-back">&larr; Tools</a>
<div id="api-explorer"></div>
</body>
</html>
