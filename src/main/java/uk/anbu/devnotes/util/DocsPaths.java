package uk.anbu.devnotes.util;

import lombok.extern.slf4j.Slf4j;

import java.nio.file.Path;

/**
 * Turns values taken from a request into paths that cannot leave their base folder (normally the
 * docs directory). Leading slashes mean "from the base folder". Symbolic links inside the folder
 * are followed, as they can only be created by whoever owns the files.
 */
@Slf4j
public final class DocsPaths {

    private DocsPaths() {
    }

    public static class OutsideDocsException extends IllegalArgumentException {
        OutsideDocsException() {
            super("Path is outside the docs folder");
        }
    }

    /** The base folder itself or anything below it. */
    public static Path resolve(Path base, String... parts) {
        Path absoluteBase = base.toAbsolutePath().normalize();
        Path target = absoluteBase;
        for (String part : parts) {
            if (part != null) {
                target = target.resolve(part.replaceFirst("^[/\\\\]+", ""));
            }
        }
        target = target.normalize();
        if (!target.startsWith(absoluteBase)) {
            log.warn("Refusing path outside {}: {}", absoluteBase, target);
            throw new OutsideDocsException();
        }
        // returned relative to the base as given, so callers can still compare against it
        Path relative = absoluteBase.relativize(target);
        return relative.toString().isEmpty() ? base : base.resolve(relative);
    }

    /** Strictly below the base folder, for anything that creates, changes or removes an entry. */
    public static Path resolveEntry(Path base, String... parts) {
        Path target = resolve(base, parts);
        if (target.equals(base)) {
            log.warn("Refusing to change the folder itself: {}", base);
            throw new OutsideDocsException();
        }
        return target;
    }
}
