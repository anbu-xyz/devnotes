@param String drawingHtml
@param String title

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <link rel="stylesheet" type="text/css" href="/css/render.css">
    <title>${title}</title>
</head>
<body class="p-8">
<h1>${title}</h1>
$unsafe{drawingHtml}
<script src="/js/excalidraw-view.js"></script>
</body>
</html>
