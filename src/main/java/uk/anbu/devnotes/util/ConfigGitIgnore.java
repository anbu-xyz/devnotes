package uk.anbu.devnotes.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Keeps files that are only this machine's state, such as a timer, out of the docs' git history. */
public final class ConfigGitIgnore {

    private ConfigGitIgnore() {
    }

    /** Lists the file in the folder's {@code .gitignore}, unless it is there already. */
    public static void add(Path configDirectory, String fileName) throws IOException {
        var gitIgnore = configDirectory.resolve(".gitignore");
        if (!Files.exists(gitIgnore)) {
            Files.writeString(gitIgnore, fileName + "\n", StandardCharsets.UTF_8);
            return;
        }
        var content = Files.readString(gitIgnore, StandardCharsets.UTF_8);
        if (!content.lines().anyMatch(line -> line.strip().equals(fileName))) {
            Files.writeString(gitIgnore, content + "\n" + fileName, StandardCharsets.UTF_8);
        }
    }
}
