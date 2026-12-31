# Common Tasks for AI Agents

| Task | Where to look / what to change |
|---|---|
| Add a new code-fence type | `CodeBlockTransformer.java`, then add a translator class |
| Add a new inline tag transformer | Create a `CustomNode` subclass, a `NodeRenderer`, and a transformer class in `markdown/`; register in the parser/renderer chain |
| Change inline Groovy expression delimiters | Edit `GroovyInlineTransformer.OPEN` / `CLOSE` constants; update `GroovyInlineTransformerSpec` |
| Change inline Groovy error rendering | Edit `GroovyInlineNodeRenderer.render` and the `.groovy-inline-error` CSS class |
| Change inline red text CSS class or tag | Edit `RedTextNodeRenderer.render` and update the `.color-red` style in `static/css/style.css` |
| Add a new symbol shortcut token | Add an entry to the token map in `SymbolTransformer.java`; document the new token in README and docs/agents/markdown-pipeline.md |
| Change an existing symbol shortcut | Edit the matching token string or replacement character in `SymbolTransformer.java` |
| Add a new REST endpoint | New class in `controller/`, register as `@RestController` |
| Change groovy fence identifier | Edit the `"groovy-exec"` string in `CodeBlockTransformer.java` and `GroovyRefreshController.isGroovyBlock`; update the hidden-info string `"hidden-groovy-exec"` in `CodeBlockTransformer`; update the CSS selector in `style.css` and the JS querySelector in `markdown.js`; update the test helper `groovyFenceFromLiteral` in `GroovyRefreshControllerSpec` |
| Change groovy block refresh endpoint | Edit `GroovyRefreshController.java` |
| Change how groovy block ID is computed | Edit `FileBasedCache.generateHash` and update `CodeBlockTransformer` + `GroovyRefreshController` accordingly |
| Add a new output type to groovy blocks | Add a `case` to `GroovyRenderer.convertOutputToNode`; add an `<option>` in `groovy-playground.jte`; document in README |
| Add a new config field to groovy blocks | Add field to `GroovyCodeblockConfig` (POJO in `markdown/code/groovyblock/`); handle in `GroovyRenderer.parseYamlConfig`; update `GroovyRendererSpec` |
| Change the groovy YAML/script separator token | Edit the `separator` constant in `GroovyRenderer.parseYamlConfig` |
| Add menu items to the groovy block context menu | Edit `setupGroovyBlockControls` in `markdown.js`; add a new `action` case in `setupGroovyBlockActionHandler` |
| Change the groovy block wrapper structure | Edit `GroovyRenderer.wrapInGroovyBlock` and `convertNodeToHtml` |
| Add a new datasource driver | Add the JDBC dependency in `pom.xml` |
| Change default data-block row limit | `devnotes.sql.maxRows` in `application.yaml` or override in data-block YAML |
| Add a new jte view template | `src/main/jte/` (dev profile) or `src/main/resources/templates/` |
| Change cache key logic | `YamlCodeblockConfig.checksum()` in `markdown/code/datablock/` |
| Add a scheduled job | New class in `scheduled/`, configure via Quartz or `@Scheduled` |
| Add a column field to database-metadata | `DatabaseMetadataConfig.ColumnConfig` + translator `buildHtmlBlock` + `database-metadata-diff.jte` |
| Change the diff output layout | Edit `src/main/jte/database-metadata-diff.jte` |
| Add a new column format type (e.g. date-format) | Add field to `YamlCodeblockConfig.ColumnFormatConfig`, then handle it in `DataBlockTranslator.createTdTag` |
| Change JDBC type → Java type mapping | Edit `JdbcTypeMapper.toJavaType` |
| Change how type strings are formatted (e.g. suppress size) | Edit `JdbcTypeMapper.formatType` and `JdbcTypeMapper.isNoSizeType` |
| Add support for a new DB product in fetch-metadata | Add a `case` to `JdbcTypeMapper.resolveTypeFieldName` and add the new type field to `DatabaseMetadataConfig.ColumnConfig` |
| Change fetch-metadata output path or format | `JdbcDatabaseController.saveAllTablesAsMarkdownFile` |
| Change encryption algorithm | `EncryptionService.ALGORITHM` constant; update `IV_LEN` if switching away from GCM |
| Change PBKDF2 iteration count | `EncryptionService.KDF_ITERS`; higher = slower brute-force, slower activation |
| Rotate the passphrase / re-key | Navigate to `/config/encryption-key/change` (or use the **Change Passphrase** button on `/config/encryption-key`); `reEncryptAndSave()` is called automatically |
| Disable encryption (revert to plain text) | Do not supply passphrase after restart; `saveDataSourceConfigs()` writes plain text when `isKeySet()` is false |
| Change minimum passphrase length | `EncryptionService.MIN_PASSPHRASE_LEN` constant |
| Change the encrypted-password inline warning style | Edit `.enc-key-needed` in `static/css/style.css` |
| Change where the user lands after entering passphrase | Modify `isSafeReturnTo()` in `EncryptionKeyController` or the `returnUrl` built in `DataBlockTranslator.buildEncKeyNeededBlock()`; without a `returnTo` the controller now redirects to `GET /config/encryption-key` (showing the "key active" state) instead of `/config` |
| Add a field to flash cards | Add to `FlashCard.java`; update `Sm2Algorithm` if it affects scheduling; update `edit-card.jte` if it should be user-editable |
| Change the SM-2 scheduling formula | Edit `Sm2Algorithm.apply`; update `Sm2AlgorithmSpec` regression tests |
| Change how flash card stats are computed | Edit `FlashCardService.buildStats` / `computeStreak`; add or update `FlashCardServiceSpec` tests |
| Add a new flash card endpoint | Add handler to `FlashCardController`; add a jte template if needed |
| Change flash card storage location | Edit `FlashCardService.flashcardsRoot()` |
| Change flash card filename generation | Edit `FlashCardController.slugify` |
| Change the edit-lock heartbeat interval (client) | Edit the `setInterval` period in `startEditLockHeartbeat()` in `static/js/markdown.js` |
| Change the edit-lock expiry timeout (server) | Edit `EditLockService.LOCK_TIMEOUT`; update `EditLockServiceSpec` expiry tests |
| Change the edit-lock dialog message or buttons | Edit `<dialog id="edit-lock-dialog">` in `jte/render/markdown.jte` |
| Change the edit-lock dialog style | Edit `dialog.edit-lock-dialog` and `.edit-lock-force-btn` in `static/css/style.css` |
| Disable the Force Edit button | Remove the `.edit-lock-force-btn` button and `openEditModeForce()` from `markdown.js` |
| Change the Groovy execute-file endpoint | Edit `GroovyFileExecuteController.executeFile`; update `GroovyFileExecuteControllerSpec` |
| Change which file types show the Execute menu item | Edit the `@if(entry.fileType().equals("groovy"))` guard in `directory-listing.jte` |
| Change the execute dialog layout or fields | Edit `<dialog id="groovy-exec-dialog">` in `directory-listing.jte` and the corresponding handlers in `directory-listing.js` |
| Change the "(empty)" placeholder text or style | Edit `setExecOutput` in `directory-listing.js`; update `.groovy-exec-output-empty` in `directory-listing.css` |
| Change the STDERR output colour in the execute dialog | Edit `.groovy-exec-stderr-output` in `directory-listing.css` |
| Add a new exchange-rate currency symbol | Add a `case` to `DataBlockTranslator.resolveTargetCurrency`; document in README |
| Change exchange-rate storage location | Edit `ExchangeRateService.ratesFile()` |
| Change exchange-rate YAML format | Edit `ExchangeRateService.save()` and `init()`; update tests |
| Change CSV upload header-detection logic | Edit the `headerSkipped` guard in `ExchangeRateController.uploadRates` |
| Change CSV upload validation rules | Edit `ExchangeRateController.uploadRates`; update `ExchangeRateControllerSpec` upload tests |
| Add a new currency-error CSS style | Edit `.data-block-no-rate` / `.data-block-currency-error` in `static/css/style.css` |
| Change which file extensions are treated as images | Edit `ImageController.isImage()` - used by both the image-serving endpoint and `ImageAuditService` |
| Change image-audit path-resolution logic | Edit `ImageAuditService.audit()` visitor |
| Add extra columns / detail to the image-audit results page | Edit `jte/tools/image-audit.jte` |
| Change todo colour thresholds or defaults | Edit `TodoConfig.ThresholdValues` / `DueInThresholdValues` field initialisers |
| Add a new colour level to todo blocks | Add CSS class + extend `TodoBlockTranslator.computeRowClass` threshold logic |
| Change todo colour-coding logic | Edit `TodoBlockTranslator.computeAgeClass`, `computeDueInClass`, and `higherCriticality` |
| Change todo table columns or header labels | Edit `TodoBlockTranslator.buildHtmlBlock` |
| Add a new field to todo items (e.g. priority) | Add field to `TodoConfig.TodoItem`, handle in `buildHtmlBlock`; add CSS if needed |
| Change todo status badge styling | Edit `.todo-status-badge`, `.todo-status-not-started/in-progress/completed` in `static/css/style.css` |
| Change completed-item visual style | Edit `.todo-completed` and `.todo-completed .todo-summary` in `static/css/style.css` |
| Change next-state button style | Edit `.todo-next-state-btn` in `static/css/style.css` |
| Change the status cycle order | Edit `TodoStatusController.nextStatus` |
| Change the filter-checkbox labels | Edit `TodoBlockTranslator.makeFilterLabel` calls in `buildHtmlBlock` |
| Change filter visibility logic (e.g. hide items with no status) | Edit `applyTodoFilters` in `static/js/markdown.js` |
| Change the auto-created-date injection logic | Edit `TodoCreatedDateFiller.injectCreatedDates` |
| Change the "+ Add" button position or label | Edit `TodoBlockTranslator.buildHtmlBlock` - the button is appended last inside `.todo-filters` |
| Change the add-item dialog fields or layout | Edit `setupTodoItemDialogHandler` in `static/js/markdown.js` |
| Change add-item dialog styling | Edit `dialog#todo-item-dialog` and `.todo-add-dialog-*` rules in `static/css/style.css` |
| Change which fields are sent to `POST /todo/add-item` | Edit the `payload` object in `setupTodoItemDialogHandler` and the `addItem` method in `TodoStatusController` |
| Change edit button position or label | Edit `TodoBlockTranslator.buildHtmlBlock` - the `.todo-edit-btn` button is the last child of `.todo-item-header` |
| Change edit button style | Edit `.todo-edit-btn` in `static/css/style.css` |
| Change which fields are sent to `POST /todo/edit-item` | Edit the `payload` object in `setupTodoItemDialogHandler` and the `editItem` method in `TodoStatusController` |
| Change item data encoding (fields available in edit dialog) | Edit `TodoBlockTranslator.toItemJson` and the pre-fill block in `setupTodoItemDialogHandler` |
| Change rest block HTTP client timeout defaults | Edit `RestCodeblockConfig.timeoutSeconds` default and `RestBlockTranslator.executeHttpRequest` |
| Add a new HTTP method to rest blocks | Add a `case` to the `switch (method)` in `RestBlockTranslator.executeHttpRequest` |
| Change rest block cache key logic | Edit `RestCodeblockConfig.checksum()` |
| Change how rest block nested objects are rendered | Edit `RestBlockTranslator.buildNestedMapTable` / `buildNestedListTable` |
| Change rest block row normalisation | Edit `RestBlockTranslator.normalizeToRows` |
| Add a new format type to rest block column-formats | Add field to `RestCodeblockConfig.ColumnFormatConfig`; handle in `RestBlockTranslator.createTdTag` |
| Change rest block refresh endpoint | Edit `RestBlockRefreshController.java` |
| Add menu items to the rest block context menu | Edit `setupRestBlockControls` in `markdown.js`; add a new `action` case in `setupRestBlockActionHandler` |
| Change the inline block editor dialog layout | Edit `<dialog id="block-editor-dialog">` in `jte/render/markdown.jte`; update `.block-editor-*` CSS in `style.css` |
| Change the CM6 language used for data block editing | Edit the `lang` argument passed to `window.initBlockEditorCM` inside `setupBlockEditorDialog()` in `markdown.js` |
| Change the inline block edit endpoint (data) | Edit `DataBlockRefreshController.editDataBlock` and the fetch URL in `setupBlockEditorDialog()` in `markdown.js` |
| Change the inline block edit endpoint (groovy) | Edit `GroovyRefreshController.editGroovyBlock` and the fetch URL in `setupBlockEditorDialog()` in `markdown.js` |
| Change the conflict detection timestamp field | Edit `fileLastModified` handling in both `DataBlockRefreshController.editDataBlock` and `GroovyRefreshController.editGroovyBlock`; update the client-side read of `#md-last-modified-time-viewer` in `markdown.js` |
| Change how the edited block is re-rendered after save | Edit the DOM-replacement logic in the Save handler inside `setupBlockEditorDialog()` in `markdown.js` |
| Change the mermaid playground default diagram | Edit `MermaidPlaygroundController.DEFAULT_CONTENT` |
| Change the mermaid playground autosave path | Edit `MermaidPlaygroundController.AUTOSAVE_RELATIVE_PATH` |
| Change the groovy playground default script | Edit `GroovyPlaygroundController.DEFAULT_SCRIPT` |
| Change the groovy playground autosave paths | Edit `GroovyPlaygroundController.AUTOSAVE_SCRIPT_PATH` / `AUTOSAVE_MODE_PATH` |
| Add a render mode to the groovy playground select | Add a `case` to `GroovyRenderer.convertOutputToNode` and an `<option>` in `groovy-playground.jte` |
| Add a new front-matter field (e.g. `author`) | Add accessor to `FrontMatter.from()` (extract from `extra` into a named field); update `markdown-viewer.jte` to render it; add test cases to `FrontMatterParserSpec` |
| Change the default page type | Edit `FrontMatter.empty()` and the `from()` fallback; update `isEmpty()` guard to match |
| Add a new deck-level metadata field (e.g. `transition`) | Add field to `DeckMetadata`, read it in `DeckMetadata.from()`; propagate in `SlidesRenderer.render` and `slides.jte`/`slides.css` as needed |
| Change the slide separator regex | Edit `SlidesParser.SEPARATOR` |
| Change heading-divider splitting logic | Edit `SlidesParser.applyHeadingDivider` |
| Add a new per-slide metadata field | Add field to `SlideMetadata.Pojo` + record; handle in `SlidesRenderer.renderSlide` |
| Change speaker-note extraction syntax | Edit `SlidesParser.extractRevealNotes` / `removeRevealNoteLines` |
| Change slide navigation keyboard shortcuts | Edit the `onKeyDown` switch in `slides.js` |
| Add a new presentation theme | Add a `.slide-deck[data-theme="..."] .slide` rule to `slides.css`; document in README |
| Change the mermaid theme used in slides | Edit `mermaid.initialize({ theme: ... })` in `slides.jte`; the value is intentionally separate from the wiki-page theme picker |
| Change the slides outer shell (head/scripts) | Edit `jte/render/slides.jte` |
| Change the slides nav bar layout | Edit `jte/render/slides-viewer.jte` and `.slide-navigation` in `slides.css` |
| Change front-matter tag badge style | Edit `.fm-tag` in `static/css/style.css` |
| Change front-matter description style | Edit `.fm-description` in `static/css/style.css` |
| Change where front-matter metadata is rendered | Edit `markdown-viewer.jte` - the `fm-metadata` div is placed before `$unsafe{htmlContent}` |
| Disable front-matter title override | Remove or guard the `frontMatter.title()` override in `MarkdownController.markdownViewer` and `fetchMarkdownContent` |

---

## Automatic commits and `index.lock`

`scheduled/GitScheduledTasks` calls `GitService` every 5 minutes. `service/StaleGitLock` clears a leftover
`.git/index.lock`: the app's own at once, told by the `.git/devnotes-autocommit` marker it keeps while
committing, and any other after 30 minutes. `module/RunningGit` must first find no `git` that could be using it,
and the lock stays if that cannot be checked. A long-running `git` process on Windows, such as
`git fsmonitor--daemon`, keeps it, as Java cannot read what it is doing there. Tools with their own Git library
are not seen.
