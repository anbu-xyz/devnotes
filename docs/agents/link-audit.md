# Link Audit Tool

`GET /tools/link-audit` checks the links of every page (hidden folders and `node_modules` are skipped).

| List | Meaning |
|---|---|
| **Broken links** | `[[page]]` or `[text](file)` whose page or file does not exist |
| **Ambiguous links** | a `[[name]]` that several pages have, none beside the page or at the top |
| **Unlinked pages** | pages no other page links to (`index.md` aside); information only |

`[[...]]` resolves with `WikiPageIndex`; an ordinary link resolves from the docs folder, as the page
view opens it. Not checked: code, HTML, front matter, images (see `image-audit.md`), text in `[red]`
or `[groovy]`, links with a scheme, `#anchors`, and links inside fenced blocks such as todo lists.

`POST /tools/link-audit/preview` and `/apply` take `page`, `start`, `version` (hash of the file when
checked), `action` (`RETARGET` or `REMOVE`) and `target`. Only that link's characters are replaced.
Refused when the file has changed (409), is open in the editor (409), or the target page is missing (400).

**Key files:** `service/LinkAuditService.java`, `controller/LinkAuditController.java`,
`jte/tools/link-audit.jte`, `static/js/link-audit.js`.
