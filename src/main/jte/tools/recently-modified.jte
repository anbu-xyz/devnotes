@import uk.anbu.devnotes.types.RecentlyModifiedListEntry
@import java.net.URLEncoder
@import java.nio.charset.StandardCharsets
@import java.util.List

@param List<RecentlyModifiedListEntry> changed
@param List<RecentlyModifiedListEntry> viewed
@param boolean checking

<!DOCTYPE html>
<html lang="en">

<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Recent pages</title>
    <link rel="stylesheet" type="text/css" href="/css/style.css">
    <link rel="stylesheet" type="text/css" href="/css/recent.css">
</head>

<body>
<div class="recent-columns">
    <section>
        <h2>Recently changed</h2>
        @if(checking)
            <p id="recent-status">Checking for changes…</p>
        @endif
        <div class="search-results" id="recent-changed">
            @if(changed.isEmpty())
                <p>No pages found</p>
            @endif
            @for(RecentlyModifiedListEntry result : changed)
                <div class="search-result-item">
                    <a href="${"/markdown?filename=" + URLEncoder.encode(result.fileName(), StandardCharsets.UTF_8).replace("+", "%20").replace("%2F", "/")}">${result.fileName()}</a>
                    <span>${result.howLongAgo()}</span>
                </div>
            @endfor
        </div>
    </section>
    <section>
        <h2>Recently viewed</h2>
        <div class="search-results" id="recent-viewed">
            @if(viewed.isEmpty())
                <p>No pages viewed yet</p>
            @endif
            @for(RecentlyModifiedListEntry result : viewed)
                <div class="search-result-item">
                    <a href="${"/markdown?filename=" + URLEncoder.encode(result.fileName(), StandardCharsets.UTF_8).replace("+", "%20").replace("%2F", "/")}">${result.fileName()}</a>
                    <span>${result.howLongAgo()}</span>
                </div>
            @endfor
        </div>
    </section>
</div>

@if(checking)
    <script src="/js/recent.js"></script>
@endif
</body>

</html>
