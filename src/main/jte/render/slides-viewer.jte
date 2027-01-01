@param String slidesHtml
@param String title
@param String markdownFile
@param String lastModifiedTime
@param int slideCount

<!DOCTYPE html>
<html>
<head>
    <meta charset="utf-8">
    <title>${title}</title>
</head>
<body>
<div id="slidesContainer">
    $unsafe{slidesHtml}
    <nav class="slide-navigation">
        <button id="prevSlide" class="slide-nav-btn" title="Previous slide (← ↑)">&#8249;</button>
        <span class="slide-counter">1 / ${slideCount}</span>
        <button id="nextSlide" class="slide-nav-btn" title="Next slide (→ ↓ Space)">&#8250;</button>
        <button id="toggleNotes" class="slide-nav-btn" title="Toggle speaker notes (n)">Notes</button>
        <button id="toggleFullscreen" class="slide-nav-btn" title="Fullscreen (f)">⛶</button>
        <button id="exportPdf" class="slide-nav-btn" title="Save as PDF (opens the print dialog)"
                data-slide-count="${slideCount}">PDF</button>
        <a class="slide-nav-btn slide-edit-link"
           href="/markdown?filename=${markdownFile}&edit=true"
           title="Edit in wiki">&#9998;</a>
    </nav>
    <span hidden id="md-file-path">${markdownFile}</span>
    <script src="/js/slides-viewer.js"></script>
</div>
</body>
</html>