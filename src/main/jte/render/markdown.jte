@param String markdownFile
@param String title
@param boolean editMode
@param boolean isSlides
@param String directoryName
@param java.util.Map<String, Object> urlQueryParams
<!DOCTYPE html>
<html lang="en">
    <head>
        <meta charset="utf-8">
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
            <div class="block-editor-body">
                <div id="block-editor-cm-mount"></div>
                <aside id="block-editor-help" aria-label="Data block options" hidden>
                    <h4>Basics</h4>
                    <dl>
                        <dt><code>source</code></dt>
                        <dd>A datasource name from <code>/config</code>. Required.
<pre>source: datasource1</pre></dd>
                        <dt><code>query</code></dt>
                        <dd>The SQL to run. Required. Use <code>|</code> to write it on several lines.
<pre>query: |
  SELECT id, name
  FROM users</pre></dd>
                        <dt><code>header</code></dt>
                        <dd>A heading above the column names. Not shown when transposed or for a single combined column. Default: none.
<pre>header: Open trades</pre></dd>
                        <dt><code>name</code></dt>
                        <dd>What agents call the block. Default: block-1, block-2, by position.
<pre>name: open-trades</pre></dd>
                        <dt><code>description</code></dt>
                        <dd>Tells agents what the rows are. Default: none.
<pre>description: One row per open trade</pre></dd>
                    </dl>
                    <h4>Parameters</h4>
                    <dl>
                        <dt><code>:name</code></dt>
                        <dd>In the query, a value passed to the database as a bound parameter. No quotes around it.
<pre>WHERE status = :status
  AND id IN (:ids)</pre></dd>
                        <dt><code>parameters</code></dt>
                        <dd>Default values. The page URL wins, then a <code>parameter</code> block above, then these.
<pre>parameters:
  status: OPEN
  ids: [1, 2, 3]</pre></dd>
                        <dt><code>parameters.&lt;name&gt;.value</code></dt>
                        <dd>The long form, for giving a type.
<pre>parameters:
  from:
    value: "2026-01-01"
    type: date</pre></dd>
                        <dt><code>parameters.&lt;name&gt;.type</code></dt>
                        <dd><code>integer</code>, <code>long</code>, <code>double</code>, <code>decimal</code>, <code>boolean</code>, <code>string</code>, <code>date</code> or <code>timestamp</code>. Also applies to values from the URL. Default: none.</dd>
                    </dl>
                    <h4>Rows and columns</h4>
                    <dl>
                        <dt><code>options</code></dt>
                        <dd>Holds <code>row-limit</code> and <code>columns</code>, below.</dd>
                        <dt><code>options.row-limit</code></dt>
                        <dd>The most rows fetched. Default: 100. A block without <code>options</code> uses the maximum set on <code>/config</code>.
<pre>options:
  row-limit: 50</pre></dd>
                        <dt><code>options.columns</code></dt>
                        <dd>Show only these columns, in the order of the query. Default: all.
<pre>options:
  columns: [id, name]</pre></dd>
                        <dt><code>columns-to-exclude</code></dt>
                        <dd>Columns to leave out. Default: none.
<pre>columns-to-exclude: [password]</pre></dd>
                    </dl>
                    <h4>Layout</h4>
                    <dl>
                        <dt><code>transpose</code></dt>
                        <dd>Show columns as rows. Default: <code>false</code>.
<pre>transpose: true</pre></dd>
                        <dt><code>combine-single-column</code></dt>
                        <dd>Show a one-column result as one line. Default: <code>true</code>.
<pre>combine-single-column: false</pre></dd>
                        <dt><code>hide-row-count</code></dt>
                        <dd>Never show the total rows. Default: <code>false</code>.
<pre>hide-row-count: true</pre></dd>
                        <dt><code>hide-row-count-when-less-than</code></dt>
                        <dd>Show the total only from this many rows. Default: 10.
<pre>hide-row-count-when-less-than: 1</pre></dd>
                    </dl>
                    <h4>Column formats</h4>
                    <dl>
                        <dt><code>column-formats</code></dt>
                        <dd>Settings per column, by name in any case.
<pre>column-formats:
  amount:
    number-format: "#,##0.00"</pre></dd>
                        <dt><code>column-formats.&lt;col&gt;.number-format</code></dt>
                        <dd>A Java DecimalFormat pattern. Default: <code>#,##0.00</code> for decimals, as is for whole numbers.
<pre>number-format: "0.00000"</pre></dd>
                        <dt><code>column-formats.&lt;col&gt;.template</code></dt>
                        <dd>Replaces the cell text. <code>{value}</code> is this cell, <code>{other}</code> another shown column.
<pre>template: "{value} ({status})"</pre></dd>
                        <dt><code>column-formats.&lt;col&gt;.link</code></dt>
                        <dd>Makes the cell a link. Only <code>http</code>, <code>https</code>, <code>mailto</code> and <code>/...</code> addresses.
<pre>link: "https://example.com?id={value}"</pre></dd>
                        <dt><code>column-formats.&lt;col&gt;.format</code></dt>
                        <dd><code>json-pretty</code> shows JSON indented.
<pre>format: json-pretty</pre></dd>
                    </dl>
                    <h4>Currency columns</h4>
                    <dl>
                        <dt><code>$ £ €</code></dt>
                        <dd>A column name starting with one of these converts values such as <code>GBP 200</code> to USD, GBP or EUR, using the exchange rates.
<pre>query: SELECT price AS "$price" FROM t</pre></dd>
                    </dl>
                </aside>
            </div>
            <div class="block-editor-error" id="block-editor-error" style="display:none"></div>
            <div class="block-editor-actions">
                <button id="block-editor-help-btn" type="button" hidden>Hide help</button>
                <button id="block-editor-cancel-btn" type="button">Cancel</button>
                <button id="block-editor-save-btn" type="button" class="btn-blue-glow">Save</button>
            </div>
        </dialog>
        <script src="/js/schema-check.js"></script>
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

