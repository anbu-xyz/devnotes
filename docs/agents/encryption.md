# Password Encryption

Datasource passwords are encrypted at rest using **AES-256-GCM**.  The AES key is derived
from an operator-supplied passphrase via **PBKDF2WithHmacSHA256** (600 000 iterations, 16-byte
random salt) and held only in JVM memory - it is never persisted.

**Key lifecycle:**

1. On startup `EncryptionService.secretKey` is `null` (key absent).
2. Operator POSTs a passphrase to `POST /config/encryption-key`.
3. `EncryptionService.setPassphrase(passphrase, saltFile)` derives the key, runs a
   round-trip self-test, and stores the `SecretKey` in a `volatile` field.
4. `ConfigServiceImpl.reEncryptAndSave()` is called: datasources are reloaded from disk
   (decrypting any existing `ENC(...)` tokens), then saved back with all passwords encrypted.
5. On success the controller redirects back to `GET /config/encryption-key` (or `returnTo` if
   supplied), which now renders the "key active" status with **Change Passphrase** and
   **Back to Config** buttons - no activation form is shown.

**On-disk token format:**

```
ENC( Base64URL( [12-byte IV] ++ [ciphertext + 16-byte GCM tag] ) )
```

**Backward compatibility:** plain-text passwords in an existing `datasource.yaml` are
loaded as-is when no passphrase is set, and are encrypted on the first save after activation.

**Inline warning when key is absent (`enc-key-needed`):**

When a markdown page contains a `data` block that references a datasource whose
password is stored as `ENC(...)` but no passphrase has been entered yet, the render pipeline
detects this early and emits an amber warning `<div class="enc-key-needed">` in place of the
query result.  Detection test (used in `DataBlockTranslator` and `CodeBlockTransformer`):

```java
EncryptionService.isEncrypted(ds.password()) && !configService.isEncryptionKeySet()
```

The warning contains a direct link to `/config/encryption-key?returnTo=<current-page-url>`.
After the passphrase is accepted the controller redirects back to the original page.

`EncryptionKeyController` accepts an optional `returnTo` query/body parameter on both GET and
POST.  `isSafeReturnTo()` validates it (must start with `/`, must not contain `://`) before
using it as the redirect target.  `returnTo` is passed to `encryption-key.jte` via the model
and embedded as a hidden `<input>` in the form - **not** in the `action` URL - to avoid Spring
receiving the parameter twice (once from the URL query-string and once from the POST body) and
joining the values with a comma.

`GET /config/encryption-key` serves two states based on `EncryptionService.isKeySet()`:

- **Key not set** - renders the activation form only (title: "Activate Encryption").
- **Key set** - renders an "active" status banner with three buttons: *Return to page* (only
  when `returnTo` is present), *Change Passphrase* (→ `/config/encryption-key/change`), and
  *Back to Config*.  No form is shown.

`GET/POST /config/encryption-key/change` is a dedicated page for replacing an active
passphrase.  On success it always redirects back to `GET /config/encryption-key`.

The `POST /datablock/fragment` refresh path (`DataBlockRefreshController`) applies the same guard
and returns `200 text/html` with the warning HTML so HTMX can swap it in.

**Key files:**

| File | Role |
|---|---|
| `service/EncryptionService.java` | AES-256-GCM encrypt/decrypt; PBKDF2 key derivation; salt file management |
| `controller/EncryptionKeyController.java` | `GET/POST /config/encryption-key` - activation form (key absent) or status+buttons (key active); `GET/POST /config/encryption-key/change` - change-passphrase form; `returnTo` redirect support |
| `jte/tools/encryption-key.jte` | Activation UI when key absent (status banner, confirm input, Alpine.js mismatch guard, hidden `returnTo` input); or status banner + action buttons when key is active |
| `jte/tools/encryption-key-change.jte` | Change-passphrase form (confirm input, Alpine.js mismatch guard; always POSTs to `/config/encryption-key/change`) |
| `<docsDirectory>/config/encryption.salt` | PBKDF2 salt (hex, not secret; generated once; must be backed up) |
| `static/css/style.css` | `.enc-key-needed` amber warning class |
