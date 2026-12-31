@param String initialContent
@param String initialRenderMode
@param boolean nodeAvailable
@param String nodeDescription
<!DOCTYPE html>
<html lang="en">
<head>
    <link rel="stylesheet" type="text/css" href="/css/render.css">
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>JavaScript Playground</title>
    <link rel="stylesheet" type="text/css" href="/css/playground.css">
</head>
<body data-playground="javascript" data-render-mode="${initialRenderMode}">
<div class="container">
    <div class="panel" id="left">
        <div class="header">
            <div class="controls">
                <button id="saveBtn" class="secondary" disabled title="No save location set - use Save as... first">Save</button>
                <button id="saveAsBtn" class="secondary">Save as...</button>
            </div>
            <div class="controls">
                <label class="mode-label" for="renderMode">Mode:</label>
                <select id="renderMode">
                    <option value="text">text</option>
                    <option value="html">html</option>
                    <option value="csv-table">csv-table</option>
                    <option value="csv-table-with-header">csv-table-with-header</option>
                </select>
            </div>
            <div class="controls">
                <span id="saveStatus" aria-live="polite"></span>
                <button id="runBtn" title="Ctrl+Enter" disabled="${!nodeAvailable}">▶ Run</button>
                <button id="resetBtn" class="secondary">Reset</button>
            </div>
        </div>
        @if(nodeAvailable)
            <div class="node-info">${nodeDescription}</div>
        @else
            <div class="node-info missing">${nodeDescription}</div>
        @endif
        <div id="saveAsRow">
            <input type="text" id="saveAsInput" placeholder="Relative path, e.g. scripts/my-script.js" aria-label="Save path" />
            <button id="saveAsConfirmBtn">Save here</button>
            <button id="saveAsCancelBtn" class="secondary">Cancel</button>
        </div>
        <textarea id="editor" aria-label="JavaScript editor" spellcheck="false">${initialContent}</textarea>
        <div class="error" id="error" role="status" aria-live="polite" style="display:none"></div>
    </div>

    <div class="panel" id="right">
        <div class="header">
            <div class="title">Output</div>
            <div class="controls">
                <span id="runStatus" aria-live="polite"></span>
            </div>
        </div>
        <div id="preview" aria-live="polite"></div>
        <div id="busy-overlay">Running...</div>
    </div>
</div>

<script src="/js/playground.js"></script>
</body>
</html>

