---
title: Blocks
---

# Blocks

Text before.
```mermaid
graph TD

  A["x < y"] --> B
```
Text straight after.

```excalidraw
box.excalidraw
```

```excalidraw
{"type":"excalidraw","elements":[]}
```

```excalidraw
not a drawing
```

```plantuml
A -> B
```

```parameter
minimum: 2
unset:
```

```data
source: sample
query: SELECT name, age FROM pet WHERE age IS NULL OR age >= :minimum ORDER BY name
```

```data
source: missing
query: SELECT 1
```

```database-metadata
table:
  name: pet
  datasource: sample
columns:
  name:
    db-type: VARCHAR
    description: "[red]not a tag[/red]"
```

```todo
items:
  - summary: Call [[Home]]
    status: not-started
    description: |
      First line with **bold**.

      Second paragraph.
```

```rest
url: REST_URL/people
```

```groovy-exec
cache-enabled: false
---
"<p>from groovy</p>\n\n<pre>a\n\nb</pre>"
```

```groovy-exec
cache-enabled: false
output: text
---
"a < b\n\n*not emphasis*"
```

```groovy-exec
cache-enabled: false
output: code-block
---
"line one\n\nline two"
```

```groovy-exec
cache-enabled: false
output: csv-table-with-header
---
"a,b\n1,2"
```

```java
var untouched = "[red]x[/red] [[Home]] [-v-]";
```
