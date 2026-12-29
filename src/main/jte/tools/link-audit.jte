@import uk.anbu.devnotes.service.LinkAuditService.Finding
@import uk.anbu.devnotes.service.LinkAuditService.Report
@param Report report

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <link rel="stylesheet" href="/generated/css/font-awesome.min.css">
    <link rel="stylesheet" type="text/css" href="/css/style.css">
    <script src="/js/link-audit.js" defer></script>
    <title>Link Audit</title>
</head>
<body class="p-8">

<h1><i class="fas fa-link"></i> Link Audit</h1>

<datalist id="pages">
    @for(String page : report.pages())
        <option value="${page}"></option>
    @endfor
</datalist>

<h2>Broken Links <span class="badge">${report.broken().size()}</span></h2>
<p class="muted">Links to a page or file that does not exist.</p>
@if(report.broken().isEmpty())
    <p class="muted">No broken links found.</p>
@else
    <table class="db-meta-table" id="broken-links">
        <thead><tr><th>Page</th><th>Line</th><th>Link</th><th>Actions</th></tr></thead>
        <tbody>
            @for(Finding finding : report.broken())
                <tr data-page="${finding.page()}" data-start="${finding.start()}" data-version="${finding.version()}">
                    <td><a href="${finding.pageUrl()}">${finding.page()}</a></td>
                    <td>${finding.line()}</td>
                    <td class="data-block-currency-error"><code>${finding.link()}</code></td>
                    <td>
                        @for(String suggestion : finding.suggestions())
                            <button type="button" data-action="RETARGET" data-target="${suggestion}">Use ${suggestion}</button>
                        @endfor
                        <input type="text" list="pages" placeholder="Other page" aria-label="Page to point to">
                        <button type="button" data-action="RETARGET">Point to it</button>
                        <button type="button" data-action="REMOVE">Remove link</button>
                        @if(finding.canCreate())
                            <a href="${finding.missingUrl()}">Create page</a>
                        @endif
                    </td>
                </tr>
            @endfor
        </tbody>
    </table>
@endif

<hr>

<h2>Ambiguous Links <span class="badge">${report.ambiguous().size()}</span></h2>
<p class="muted">Names that several pages have. The first button is the page the link opens now.</p>
@if(report.ambiguous().isEmpty())
    <p class="muted">No ambiguous links found.</p>
@else
    <table class="db-meta-table" id="ambiguous-links">
        <thead><tr><th>Page</th><th>Line</th><th>Link</th><th>Actions</th></tr></thead>
        <tbody>
            @for(Finding finding : report.ambiguous())
                <tr data-page="${finding.page()}" data-start="${finding.start()}" data-version="${finding.version()}">
                    <td><a href="${finding.pageUrl()}">${finding.page()}</a></td>
                    <td>${finding.line()}</td>
                    <td><code>${finding.link()}</code></td>
                    <td>
                        @for(String match : finding.matches())
                            <button type="button" data-action="RETARGET" data-target="${match}">Use ${match}</button>
                        @endfor
                        <button type="button" data-action="REMOVE">Remove link</button>
                    </td>
                </tr>
            @endfor
        </tbody>
    </table>
@endif

<hr>

<h2>Unlinked Pages <span class="badge">${report.unlinked().size()}</span></h2>
<p class="muted">Pages that no other page links to. For information only.</p>
<ul id="unlinked-pages">
    @for(String page : report.unlinked())
        <li>${page}</li>
    @endfor
</ul>

<hr>
<a href="/tools" class="btn-blue-glow"><i class="fas fa-arrow-left"></i>Back to Tools</a>

</body>
</html>
