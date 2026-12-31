@param String initialContent
<!DOCTYPE html>
<html lang="en">
<head>
    <link rel="stylesheet" type="text/css" href="/css/render.css">
    <link rel="stylesheet" href="/generated/css/prism-tomorrow.min.css">
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width,initial-scale=1">
    <title>Mermaid playground</title>
    <link rel="stylesheet" type="text/css" href="/css/mermaid-playground.css">
</head>
<body>
<div class="container">
    <div class="panel" id="left">
        <div class="header">
            <div class="controls">
                <button id="saveBtn" class="secondary" disabled title="No save location set - use Save as... first">Save</button>
                <button id="saveAsBtn" class="secondary">Save as...</button>
            </div>
            <div class="controls">
                <span id="saveStatus" aria-live="polite"></span>
                <label style="display:flex;align-items:center;gap:0.3rem;font-size:0.82rem;">
                    Theme:
                    <select id="themeSelect" style="font-size:0.82rem;padding:0.15rem 0.35rem;border-radius:3px;">
                        <option value="default">Default</option>
                        <option value="dark">Dark</option>
                        <option value="neutral">Neutral</option>
                        <option value="forest">Forest</option>
                        <option value="base">Base</option>
                    </select>
                </label>
                <button id="renderBtn">Render</button>
                <button id="fullscreenBtn" class="secondary">FullScreen</button>
                <button id="resetBtn" class="secondary">Reset</button>
            </div>
        </div>
        <div id="saveAsRow">
            <input type="text" id="saveAsInput" placeholder="Relative path, e.g. diagrams/my-chart.mmd" aria-label="Save path" />
            <button id="saveAsConfirmBtn">Save here</button>
            <button id="saveAsCancelBtn" class="secondary">Cancel</button>
        </div>
        <textarea id="editor" aria-label="Mermaid editor">${initialContent}</textarea>
        <div class="error" id="error" role="status" aria-live="polite" style="display:none"></div>
    </div>

    <div class="panel" id="right">
        <div class="header">
            <div class="title">Preview</div>
            <div class="controls">
                <button id="downloadBtn" class="secondary">Download SVG</button>
            </div>
        </div>
        <div id="preview" aria-live="polite"></div>
    </div>
</div>

<link rel="stylesheet" href="/css/mermaid-zoom.css">
<script src="/js/mermaid-zoom.js"></script>
<script src="/generated/js/mermaid.min.js" charset="utf-8"></script>
<script src="/js/mermaid-playground.js"></script>
</body>
</html>

