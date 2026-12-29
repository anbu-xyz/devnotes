package uk.anbu.devnotes.service

import org.springframework.web.server.ResponseStatusException
import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path

/** Data page requests that cannot be answered. */
class DataPageRequestSpec extends Specification {

    @TempDir
    Path docs

    ConfigService config = Stub(ConfigService) {
        getDocsDirectory() >> { docs.toString() }
        getSqlMaxRows() >> 10
        isEncryptionKeySet() >> false
        getDataSourceConfig("db") >> new ConfigService.DataSourceConfig("db", "jdbc:h2:mem:requests", "sa", "", true)
        getDataSourceConfig("locked") >>
                new ConfigService.DataSourceConfig("locked", "jdbc:h2:mem:requests", "sa", "ENC(a==)", true)
        getDataSourceConfig(_) >> null
    }
    def service = new DataPageService(config, Stub(ExchangeRateService))

    static final String PAGE = '''---
agent: true
tags: "[a, , b]"
---
```data
name: ok
source: db
query: SELECT CAST(:n AS INT) AS "amount_USD", CAST(NULL AS INT) AS "b_USD"
```

```data
name: bad
source: [x
```

```data
name: noquery
source: db
```

```data
name: nosource
query: SELECT 1
```

```data
name: elsewhere
source: env/nope
query: SELECT 1
```

```data
name: locked
source: locked
query: SELECT 1
```

```data
name: failing
source: db
query: SELECT * FROM missing
```
'''

    def setup() {
        Files.writeString(docs.resolve("p.md"), PAGE)
        Files.writeString(docs.resolve("closed.md"), "---\nagent: false\n---\n")
        Files.writeString(docs.resolve("plain.txt"), PAGE)
        Files.createDirectories(docs.resolve(".hidden"))
        Files.writeString(docs.resolve(".hidden/h.md"), PAGE)
    }

    private int status(Closure action) {
        try {
            action()
        } catch (ResponseStatusException e) {
            return e.statusCode.value()
        }
        return 200
    }

    def "block #block with #values is answered with #expected"() {
        expect:
        status { service.results("p.md", block, values, false) } == expected

        where:
        block       | values                  || expected
        "ok"        | [n: 1]                  || 200
        "ok"        | [n: null]               || 400
        "ok"        | null                    || 400
        "ok"        | [n: []]                 || 400
        "ok"        | [n: [null]]             || 400
        "ok"        | [n: [a: 1]]             || 400
        "ok"        | [n: [[1]]]              || 400
        "ok"        | [other: 1]              || 400
        "gone"      | null                    || 404
        "block-2"   | null                    || 422
        "noquery"   | null                    || 422
        "nosource"  | null                    || 422
        "elsewhere" | null                    || 422
        "elsewhere" | [n: 1]                  || 422
        "locked"    | null                    || 423
        "locked"    | [n: 1]                  || 400
        "failing"   | null                    || 502
    }

    def "only opted-in markdown pages are listed or read"() {
        expect:
        service.pages(null, null)*.path() == ["p.md"]
        service.pages(" ", " ").size() == 1
        service.pages(null, "zz").empty
        status { service.page(" ") } == 400
        status { service.page("closed.md") } == 404
        status { service.page("plain.txt") } == 404
        status { service.page("gone.md") } == 404
        service.page("p.md").blocks().size() == 7
    }
}
