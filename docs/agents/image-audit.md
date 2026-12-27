# Image Audit Tool

`GET /tools/image-audit` scans every `.md` file and every image file under `docsDirectory` and
produces two lists:

| List | Meaning |
|---|---|
| **Orphaned images** | Image files on disk (`.png`, `.jpg`, `.jpeg`, `.gif`, `.svg`, `.bmp`, `.webp`, `.tiff`, `.tif`, `.ico`) not referenced by any markdown file |
| **Broken links** | `![...](...)` image links in markdown files that resolve to a path that does not exist on disk |

**Path resolution rules applied by `ImageAuditService.audit()`:**

| Link form | Resolved as |
|---|---|
| `http://...` / `https://...` | Ignored (external) |
| `/plantumlContent?...` | Ignored (synthetic plantuml link) |
| `/path/to/img.png` | `<docsDir>/path/to/img.png` (absolute from docs root) |
| `relative/img.png` | Relative to the markdown file's own directory |

Results are sorted: orphaned paths alphabetically; broken links by markdown filename then image
link.  `ImageController.isImage()` (widened to `public`) is reused to identify image files by
extension.

**Key files:**

| File | Role |
|---|---|
| `service/ImageAuditService.java` | Walks docs tree; returns `ImageAuditResult` with `orphanedImages` and `brokenLinks` |
| `controller/ImageAuditController.java` | `GET /tools/image-audit` - runs audit and renders the jte page |
| `controller/ImageController.java` | `isImage(String)` - now `public`; shared by both the image-serving endpoint and the audit service |
| `jte/tools/image-audit.jte` | Two-section results page (orphaned table + broken-link table) |

---
