package uk.anbu.devnotes

import gg.jte.ContentType
import gg.jte.TemplateEngine
import gg.jte.resolve.DirectoryCodeResolver

import java.nio.file.Path

/** The application's templates, compiled once for the specs that render them. */
class TestTemplates {
    static final TemplateEngine ENGINE = TemplateEngine.create(
            new DirectoryCodeResolver(Path.of("src/main/jte")), ContentType.Html)
}
