@param String markdownFile
@param String title
@param boolean editMode
@param boolean isSlides
@param String directoryName
@param java.util.Map<String, Object> urlQueryParams
<!DOCTYPE html>
<html lang="en">
    <head>
        <link rel="stylesheet" href="/generated/css/font-awesome.min.css">
        <link rel="stylesheet" href="/generated/css/prism-tomorrow.min.css">
        <link rel="stylesheet" type="text/css" href="/css/style.css">
        <link rel="search" type="application/opensearchdescription+xml" title="devnotes" href="/opensearch.xml">
        <link rel="stylesheet" type="text/css" href="/css/markdown-page.css">
        <script src="/generated/js/htmx.min.js"></script>
        <script src="/generated/js/htmx-json-enc.js"></script>
        <script defer src="/generated/js/alpine.min.js"></script>
        <title>${title}</title>
    </head>
        <body class="p-8" data-edit-mode="${String.valueOf(editMode)}" x-data="{ editMode: ${editMode}, isSlides: ${isSlides} }">
        <div id="markdownViewer" x-cloak x-show="!editMode">
            Loading...
        </div>
        <div id="markdownEditor" x-cloak x-show="editMode">
            Loading...
        </div>
        <p hidden id="md-file-path">${markdownFile}</p>
        <button hidden id="hiddenViewButton"
                hx-trigger="click"
                hx-target="#markdownViewer"
                hx-swap="outerHTML"
                hx-select="div#markdownViewer"
                hx-get="/markdownViewer?filename=${
                    java.net.URLEncoder.encode(markdownFile, java.nio.charset.StandardCharsets.UTF_8)
                }${
                    urlQueryParams == null || urlQueryParams.isEmpty() ? "" : '&' +
                    urlQueryParams.entrySet().stream()
                        .map(e -> java.net.URLEncoder.encode(e.getKey(), java.nio.charset.StandardCharsets.UTF_8)
                                + '=' + java.net.URLEncoder.encode(String.valueOf(e.getValue()), java.nio.charset.StandardCharsets.UTF_8))
                        .collect(java.util.stream.Collectors.joining("&"))
                }">
        </button>
        <button hidden id="hiddenEditButton"
                hx-trigger="click"
                hx-target="#markdownEditor"
                hx-swap="outerHTML"
                hx-select="#markdownEditor"
                hx-get="/markdownEditor?filename=${
                    java.net.URLEncoder.encode(markdownFile, java.nio.charset.StandardCharsets.UTF_8)
                }${
                    urlQueryParams == null || urlQueryParams.isEmpty() ? "" : '&' +
                    urlQueryParams.entrySet().stream()
                        .map(e -> java.net.URLEncoder.encode(e.getKey(), java.nio.charset.StandardCharsets.UTF_8)
                                + '=' + java.net.URLEncoder.encode(String.valueOf(e.getValue()), java.nio.charset.StandardCharsets.UTF_8))
                        .collect(java.util.stream.Collectors.joining("&"))
                }">
        </button>
        <div id="codeModal" class="modal-overlay">
            <div class="modal-dialog">
                <div class="modal-copy">
                    <span id="modalCopyMessage" class="modal-copy-message" role="status"></span>
                    <button id="modalCopy" class="modal-copy-btn" type="button" title="Copy to clipboard"
                            aria-label="Copy to clipboard"><i class="fas fa-copy"></i></button>
                </div>
                <div class="modal-content">
                    <pre><code id="modalCode"></code></pre>
                </div>
            </div>
        </div>
        <div id="paste-area">
            Paste image here
        </div>
        <div hidden id="dl-current-directory-name">${directoryName}</div>
        <!-- Edit-lock dialog: shown when another session holds the edit lock -->
        <dialog id="edit-lock-dialog" class="edit-lock-dialog">
            <h2 class="edit-lock-dialog-title">&#128274; File Already Open for Editing</h2>
            <p class="edit-lock-dialog-body">
                This file is currently open for editing in another window or browser tab.
                Close that editor first, or wait - the lock expires automatically after 60 seconds of inactivity.
            </p>
            <div class="edit-lock-dialog-actions">
                <button class="edit-lock-force-btn"
                        id="edit-lock-force">
                    Force Edit
                </button>
                <button class="btn-blue-glow"
                        id="edit-lock-cancel">
                    OK
                </button>
            </div>
        </dialog>
        <!-- JavaScript -->
        <script src="/generated/js/prism-bundle.js"></script>
        <script type="module" src="/js/codemirror-setup.js"></script>
        <script src="/js/paste-image.js"></script>
        <!-- Block editor dialog: used for inline editing of data/groovy-exec blocks -->
        <dialog id="block-editor-dialog">
            <h3 class="block-editor-title">Edit Block</h3>
            <div id="block-editor-cm-mount"></div>
            <div class="block-editor-error" id="block-editor-error" style="display:none"></div>
            <div class="block-editor-actions">
                <button id="block-editor-cancel-btn" type="button">Cancel</button>
                <button id="block-editor-save-btn" type="button" class="btn-blue-glow">Save</button>
            </div>
        </dialog>
        <script src="/js/markdown.js"></script>
        <script src="/js/markdown-page.js"></script>
        <link rel="stylesheet" href="/css/mermaid-zoom.css">
        <script src="/js/mermaid-zoom.js"></script>
        <script src="/generated/js/mermaid.min.js" charset="utf-8"></script>
        <script src="/js/excalidraw-view.js"></script>
        <link rel="stylesheet" href="/css/image-size.css">
        <script src="/js/image-size.js"></script>
        <script src="/js/mermaid-theme.js"></script>
    </body>
</html>

