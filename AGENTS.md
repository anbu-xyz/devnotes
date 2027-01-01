# Agent Guidelines for devnotes

## Using the running app

To find, read, create or change data pages through the API, follow
`.agents/skills/data-pages/SKILL.md`. It covers finding the app's port and verifying the result. The build puts that file in the jar, served
at `GET /api/v1/skill`, so keep it free of anything true only inside this repository.
`docs/skills/devnotes/SKILL.md` is the home-folder skill that fetches it.

## Project Overview

**devnotes** is a personal knowledge-base tool for developers in corporate environments. It serves
markdown files as a web application and extends standard markdown with executable code blocks
(Groovy, data blocks, PlantUML, Mermaid), Git integration, a Pomodoro timer, and a
spaced-repetition flash-card system.

- **Language / Runtime:** Java 21, Spring Boot 4.x
- **Build tool:** Maven (`mvn`)
- **Test framework:** Spock (Groovy 5) + JUnit 5
- **Templating:** jte (Java Template Engine)
- **Version:** tracked in `pom.xml` (`<version>`)

---

## Build & Run

```bash
# Compile and run all tests
mvn clean test

# Full build (produces the fat jar)
mvn clean package

# Run the application (HTTPS on port 8443 by default)
java -Ddevnotes.docsDirectory=/path/to/your/docs \
     -jar target/devnotes-<version>.jar prod
```

> The app requires TLS certificates at `tls/localtls.crt` and `tls/localtls.key`. See README for
> the `openssl` command that generates them.

### Reading the final build status (PowerShell)

Maven produces a lot of log output (application logs from tests, etc.) that can bury the
`BUILD SUCCESS` / `BUILD FAILURE` summary.  On the Windows PowerShell shell used in this
workspace, piping to `Select-String` is unreliable because the pattern filter also discards the
final summary lines.  **Capture output first, then filter:**

```powershell
$out = mvn clean test 2>&1; $out | Select-Object -Last 20
```

The last ~10 lines always contain:

```
[INFO] Tests run: <N>, Failures: 0, Errors: 0, Skipped: 0
[INFO]
[INFO] BUILD SUCCESS   (or BUILD FAILURE)
[INFO] ------------------------------------------------------------------------
[INFO] Total time:  ...
```

Do **not** use `mvn ... | Select-String ...` in a single pipeline - the pattern match causes
intermediate lines to be dropped and the `BUILD SUCCESS/FAILURE` line is often lost, requiring
multiple attempts to determine the outcome.

### Dev profile (hot-reload of jte templates)

```bash
java -Dspring.profiles.active=dev \
     -Ddevnotes.docsDirectory=/path/to/docs \
     -jar target/devnotes-<version>.jar
```

---

## Project Layout

```
src/
  main/
    java/uk/anbu/devnotes/
      controller/          # Spring MVC controllers (one per feature area)
      markdown/            # Markdown AST visitors / transformers
        code/              # Code-block translators (Groovy, data, Mermaid, parameter, database-metadata, rest)
          datablock/       # YamlCodeblockConfig POJO, parameters, saved results
          databasemetadata/ # DatabaseMetadataConfig POJO
          restblock/       # RestCodeblockConfig POJO
        groovy/            # Inline [groovy]...[/groovy] transformer + custom AST node + renderer
      mdtransform/         # Page transforms (HTML and Markdown); no app, Spring or java.sql imports (ArchUnit)
        block/             # Handlers: parameter, mermaid, excalidraw, todo
        tag/               # [red], symbols, [[links]], local links and images
      module/              # Business-logic modules (search, Groovy renderer ...)
      service/             # Spring services (config, git, pomodoro, scheduler, datasource, encryption)
                           #   EditLockService.java       - in-memory exclusive edit-lock registry; heartbeat TTL; force release
                           #   FlashCardService.java      - load/save/query cards; delegates SM-2 to Sm2Algorithm
                           #   Sm2Algorithm.java          - pure stateless SM-2 computation (no I/O, no Spring)
                           #   ExchangeRateService.java   - load/save exchange-rates.yaml; populates ExchangeRates on startup
                           #   ImageAuditService.java     - walks docsDir to find orphaned images and broken image links
      types/               # Value types (MarkdownFile, CashAmount, FlashCard, FlashCardStats, ...)
      util/                # Helpers (FileUtil, DateTimeUtil, FileBasedCache, JdbcTypeMapper)
      cash/                # Currency / exchange-rate support
      scheduled/           # Quartz-scheduled jobs
    jte/                   # jte view templates (fragments + full pages; `database-metadata-diff.jte` for diff results)
      flashcards/          # Flash-card UI templates (summary, review, new-card, edit-card)
      render/              # Standalone render pages (mermaid-playground.jte, groovy-playground.jte, ...)
    resources/
      application.yaml     # Default config (profiles: prod / dev)
      static/              # CSS, JS, images served statically
  test/
    groovy/uk/anbu/devnotes/  # Spock specifications
    java/uk/anbu/devnotes/    # JUnit tests
    resources/                # Test fixtures
```

---

## Key Configuration (`application.yaml`)

| Property | Default | Purpose |
|---|---|---|
| `devnotes.docsDirectory` | `~/docs` | Root directory for markdown files |
| `devnotes.allowedIps` | `127.0.0.1,0:0:0:0:0:0:0:1` | Client addresses that are accepted |
| `devnotes.sshKeyFile` | *(empty)* | SSH key for Git push/pull |
| `devnotes.chromeDriverLocation` | *(empty)* | Path to ChromeDriver for Selenium |
| `devnotes.sql.maxRows` | `1000` | Global default row limit for data blocks |
| `server.address` | `127.0.0.1` | Listen address. For access from other devices, set it to `0.0.0.0` and add their IPs to `devnotes.allowedIps` |
| `devnotes.allowedHosts` | `localhost,127.0.0.1,[::1]` | Host names the app may be reached by; requests from other websites are refused |
| `server.port` | `8443` | HTTPS port |

Datasource connections are configured in a separate file at
`<docsDirectory>/config/datasource.yaml`:

```yaml
myDatasource:
  url: "jdbc:postgresql://host:5432/db"
  username: "user"
  password: "pass"
```

When password encryption is active, the `password` field holds an `ENC(...)` token instead
of plain text.  A PBKDF2 salt is stored alongside in `<docsDirectory>/config/encryption.salt`.
The operator supplies the passphrase once at `/config/encryption-key` after each server
start; the derived AES-256-GCM key is kept only in JVM memory.

---

## Testing

- Tests live in `src/test/groovy` (Spock) and `src/test/java` (JUnit).
- Run with `mvn test`; reports land in `target/test-reports/`.
- Browser tests (`*IT`, Playwright) run with `mvn verify -Pe2e "-Djacoco.skip=true"`.
- Code coverage via JaCoCo (`target/site/jacoco/`).
- Spock specs follow the `*Spec` naming convention; JUnit tests follow `*Test`.
- Most specs use an embedded H2 database or mock/stub Spring beans - no external services needed.

---

## CI

GitHub Actions (`.github/workflows/ci.yml`) runs `mvn verify -Pe2e` on Linux, with the coverage limits, for pushes
to `main` and pull requests. Tests must pass on Linux as well as Windows. No deployment step is included.
A second job runs the Oracle tests (`mvn verify -Poracle`), which need Docker.

---

---

## Style Conventions

- Java source uses **Lombok** (`@Slf4j`, `@RequiredArgsConstructor`, `@SneakyThrows`, etc.).
- Prefer `Optional<Node>` return types for markdown transformers.
- HTML fragments are built with **j2html** (`TagCreator.*` static imports).
- Avoid Spring `@Autowired` field injection; use constructor injection (Lombok `@RequiredArgsConstructor`).
- Spock feature method names are written as plain-English sentences in string form.
- Use functional style where it improves readability (e.g. `map`/`filter`/`collect` on streams, `Optional.map`, etc.).
- Use `var` for local variables when the type is obvious from the right-hand side (e.g. `var config = ...` when the method name makes it clear that it's a config object).
- Use `final` for method parameters and local variables when it adds clarity or prevents bugs; omit when it adds noise.
- Use `@Slf4j` for logging; prefer parameterized messages (`log.info("... {}", var)`) over string concatenation.
- Inside a method do not modify the input parameters; if you need to transform them, assign to a new `var` (e.g. `var transformedInput = transform(input)`).
- Use pure functions where possible.
- In tests, avoid using mocks/stubs unless necessary; prefer real objects and test doubles that are as close to the real thing as possible (e.g. an embedded H2 database instead of mocking a `DataSource`).

---

## Reference Docs

Read the file for the area you are working on. If you change a feature, update its file.

| File | Read it when working on |
|---|---|
| [common-tasks.md](docs/agents/common-tasks.md) | Finding which file to change for a given task |
| [frontend-assets.md](docs/agents/frontend-assets.md) | npm packages, vendor JS/CSS, how templates load them |
| [markdown-pipeline.md](docs/agents/markdown-pipeline.md) | Rendering pipeline, inline Groovy, red text, symbol shortcuts |
| [groovy-blocks.md](docs/agents/groovy-blocks.md) | `groovy-exec` blocks |
| [data-blocks.md](docs/agents/data-blocks.md) | `data` blocks, currency conversion, column formats, parameters |
| [rest-blocks.md](docs/agents/rest-blocks.md) | `rest` blocks |
| [todo-blocks.md](docs/agents/todo-blocks.md) | `todo` blocks |
| [todo-api.md](docs/agents/todo-api.md) | REST API and OpenAPI document for todo items |
| [data-api.md](docs/agents/data-api.md) | REST API for agents over pages with data blocks; how data results are cached |
| [database-metadata.md](docs/agents/database-metadata.md) | `database-metadata` blocks, schema diff, metadata fetch |
| [block-editor.md](docs/agents/block-editor.md) | Editing a rendered block in place |
| [front-matter-and-slides.md](docs/agents/front-matter-and-slides.md) | YAML front-matter and slide decks |
| [edit-locking.md](docs/agents/edit-locking.md) | Exclusive edit locks |
| [encryption.md](docs/agents/encryption.md) | Datasource password encryption |
| [exchange-rates.md](docs/agents/exchange-rates.md) | Exchange rate storage and UI |
| [flash-cards.md](docs/agents/flash-cards.md) | Spaced-repetition flash cards |
| [script-execution.md](docs/agents/script-execution.md) | Scheduler and running scripts from the directory listing |
| [awesome-bar.md](docs/agents/awesome-bar.md) | The command box, `/go`, browser search engine |
| [playgrounds.md](docs/agents/playgrounds.md) | Mermaid, Groovy, JavaScript and Excalidraw playgrounds |
| [image-audit.md](docs/agents/image-audit.md) | Orphaned images and broken links |
| [link-audit.md](docs/agents/link-audit.md) | Broken and ambiguous links between pages |
