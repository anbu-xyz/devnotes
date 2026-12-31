# Awesome bar

One line of text that searches the docs or runs a command. It is typed into the box on the folder page's
toolbar, or into the browser's address bar.

## `GET /go?q=...` (`GoController`)

`AwesomeBar.read` picks the command from the first word, ignoring case:

| Action | Standard keywords | With text | Keyword alone |
|---|---|---|---|
| `search` | `search`, `s` | `/search?q=` | settings page |
| `locate` | `locate`, `l` | `/searchLocation?q=` (any file type; skips hidden and `.output` files) | settings page |
| `todo` | `todo`, `t` | adds to the fleeting list, then shows `Todo.md` | shows `Todo.md` |
| `open` | `open`, `o` | the page found as for `[[links]]` (`WikiPageIndex`) | `/` |
| `help` | `help` | settings page | settings page |
| `base64-encode` | `b64` | `/base64?text=` | `/base64` |
| `base64-decode` | `b64d` | `/base64?encoded=` | `/base64` |
| `jwt` | `jwt` | `/tools/jwt`, the text is dropped | `/tools/jwt` |
| `web` | `g` (Google) | its address with `%s` replaced | the site's front page |

- A line whose first word is not a keyword is searched for. So is anything after a leading `?`.
- `/awesome-bar/command?q=` redirects here.

## Settings (`/awesome-bar`)

`AwesomeBarService` keeps the commands in `<docs>/config/awesome-bar.yaml`; without the file, or when it
cannot be read, the standard commands apply. A saved file without a Base64 or `jwt` action gets it when it is
read, if its keyword is free, so these can be renamed but not removed.

`/base64` (`static/js/base64.js`) converts in the browser and fills itself from `text` or `encoded`.

```yaml
commands:
- keywords: [g]
  action: web
  url: "https://www.google.com/search?q=%s"
```

A keyword is one word, not starting with `?`, used once. A web address starts with `https://`, `http://`
or a single `/`, contains `%s` and has no spaces, so it cannot be a `javascript:` link.

## Browser search engine

The address is `https://<host>:8443/go?q=%s`. `/opensearch.xml` describes it, and the folder page, markdown
pages and the settings page link to that.

## Safety

Tokens must not get into addresses, which stay in browser history. So `jwt` passes nothing on, and
`static/js/awesome-bar.js` opens `/tools/jwt` instead of submitting a `/go` box that holds a JWT or starts
with `Bearer `. Nothing can do this for the browser's address bar.

`/go` is a `GET` that any link can reach:

- `LocalOriginFilter` refuses navigations to it from other sites.
- Adding a todo is the only change it can make. It is refused (503) for prefetch and prerender requests, for
  images and frames, and for `HEAD`.
- Commands must stay a fixed set of actions: no shell or Groovy.
- A `/go?q=todo...` link opened from another program, such as email, does add the item.
