@param String initialContent
@param String savePath
@param String loadError
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>Excalidraw playground</title>
    <link rel="stylesheet" href="/generated/js/excalidraw.css">
    <link rel="stylesheet" type="text/css" href="/css/excalidraw-playground.css">
</head>
<body>
<div class="toolbar">
    <button id="saveBtn" disabled>Save</button>
    <button id="saveAsBtn">Save as...</button>
    <span id="saveAsRow">
        <input type="text" id="saveAsInput" placeholder="e.g. diagrams/flow.excalidraw" aria-label="Save path">
        <button id="saveAsConfirmBtn">Save here</button>
    </span>
    <button id="resetBtn">Reset</button>
    <button id="downloadBtn">Download SVG</button>
    <span id="status" aria-live="polite"></span>
</div>
<div id="editor"></div>
<textarea id="initialContent" hidden data-save-path="${savePath}" data-load-error="${loadError}" data-from-file="${String.valueOf(!savePath.isEmpty() || !loadError.isEmpty())}">${initialContent}</textarea>

<script src="/js/excalidraw-assets.js"></script>
<script src="/generated/js/excalidraw.js"></script>
<script src="/js/excalidraw-playground.js"></script>
</body>
</html>
