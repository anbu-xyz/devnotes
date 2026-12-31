@param String swaggerUi

<!DOCTYPE html>
<%-- dark-mode switches on the dark theme that comes with Swagger UI --%>
<html lang="en" class="dark-mode">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>API Explorer</title>
    <link rel="stylesheet" href="${swaggerUi}/swagger-ui.css">
    <link rel="stylesheet" type="text/css" href="/css/api-explorer.css">
    <script defer src="${swaggerUi}/swagger-ui-bundle.js"></script>
    <script defer src="/js/api-explorer.js"></script>
</head>
<body>
<a href="/tools" class="explorer-back">&larr; Tools</a>
<div id="api-explorer"></div>
</body>
</html>
