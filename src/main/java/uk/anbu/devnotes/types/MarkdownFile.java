package uk.anbu.devnotes.types;

import uk.anbu.devnotes.util.DocsPaths;
import java.nio.file.Path;

public record MarkdownFile(Path docsDirectory, String fileName) {
    public MarkdownFile {
        // rejects a name that leads outside the docs folder
        DocsPaths.resolve(docsDirectory, fileName);
    }

    public boolean exists() {
        return fullPath().toFile().exists();
    }

    public Path fullPath() {
        return DocsPaths.resolve(docsDirectory, fileName);
    }
}
