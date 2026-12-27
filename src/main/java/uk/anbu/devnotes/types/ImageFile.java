package uk.anbu.devnotes.types;

import uk.anbu.devnotes.util.DocsPaths;
import java.nio.file.Path;
import java.nio.file.Paths;

public record ImageFile(String path, String filename, String docsDirectory) {

    public boolean exists() {
        return fullPath().toFile().exists();
    }

    public Path fullPath() {
        Path markdownRoot = Paths.get(docsDirectory);
        return DocsPaths.resolve(markdownRoot, path, filename);
    }
}
