@import uk.anbu.devnotes.types.AwesomeCommand
@import java.util.List

@param List<AwesomeCommand> commands
@param String errorMessage
@param boolean saved
@param String searchAddress

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Awesome Bar</title>
    <link rel="stylesheet" type="text/css" href="/css/style.css">
    <link rel="stylesheet" href="/generated/css/font-awesome.min.css">
    <link rel="search" type="application/opensearchdescription+xml" title="devnotes" href="/opensearch.xml">
    <script defer src="/js/awesome-bar.js"></script>
</head>
<body class="p-8">
<h1><a href="/tools" class="btn-blue-glow"><i class="fas fa-arrow-left"></i></a> Awesome Bar</h1>

@if(errorMessage != null)
    <div class="encryption-error">
        <i class="fas fa-exclamation-triangle"></i> ${errorMessage}
    </div>
@endif
@if(saved)
    <div class="enc-key-active">
        <i class="fas fa-check-circle"></i> Saved
    </div>
@endif

<h2>Try it</h2>
<form action="/go" method="get" class="awesome-bar-try">
    <input type="text" name="q" placeholder="Search or command" aria-label="Search or command" autocomplete="off">
    <button type="submit" class="btn-blue-glow">Go</button>
</form>
<p>Anything that does not start with a keyword is searched for in your pages. Start with <code>?</code> to search for
    text that does, such as <code>?todo list</code>.</p>

<h2>Commands</h2>
<p>Separate a keyword and its aliases with commas. Clear the keywords to remove a command. A web address needs
    <code>%s</code> where your words go.</p>
<form action="/awesome-bar" method="post">
    <table class="db-meta-table awesome-bar-commands">
        <thead>
        <tr>
            <th>Keywords</th>
            <th>What it does</th>
            <th>Web address</th>
        </tr>
        </thead>
        <tbody id="commands">
        @for(AwesomeCommand command : commands)
            <tr>
                <td><input type="text" name="keywords" value="${String.join(", ", command.keywords())}"
                           aria-label="Keywords"></td>
                <td>
                    <select name="action" aria-label="What it does">
                        @for(AwesomeCommand.Action action : AwesomeCommand.Action.values())
                            <option value="${action.id()}" selected="${action == command.action()}">${action.label()}</option>
                        @endfor
                    </select>
                </td>
                <td><input type="text" name="url" value="${command.url()}" aria-label="Web address"></td>
            </tr>
        @endfor
        </tbody>
    </table>
    <template id="new-command">
        <tr>
            <td><input type="text" name="keywords" aria-label="Keywords"></td>
            <td>
                <select name="action" aria-label="What it does">
                    @for(AwesomeCommand.Action action : AwesomeCommand.Action.values())
                        <option value="${action.id()}" selected="${action == AwesomeCommand.Action.WEB}">${action.label()}</option>
                    @endfor
                </select>
            </td>
            <td><input type="text" name="url" placeholder="https://example.com/search?q=%s" aria-label="Web address"></td>
        </tr>
    </template>
    <button type="button" class="btn-blue-glow"
            onclick="document.getElementById('commands').append(document.getElementById('new-command').content.cloneNode(true))">
        Add command
    </button>
    <button type="submit" class="btn-blue-glow">Save</button>
</form>
<form action="/awesome-bar/reset" method="post"
      onsubmit="return confirm('Replace your commands with the standard ones?')">
    <button type="submit" class="btn-blue-glow">Restore standard commands</button>
</form>

<h2>Use it from your browser</h2>
<p>Search address: <code>${searchAddress}</code></p>
<ul>
    <li><strong>Chrome and Edge:</strong> in the search engine settings, add a site search with a shortcut such as
        <code>d</code> and the address above. You can then make it the default.</li>
    <li><strong>Firefox:</strong> click in the address bar on this page and add <em>devnotes</em>.</li>
</ul>
<p>The browser must trust the app's certificate, and the app must be running.</p>
</body>
</html>
