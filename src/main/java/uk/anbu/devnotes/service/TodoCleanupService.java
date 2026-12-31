package uk.anbu.devnotes.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.anbu.devnotes.markdown.TodoCompletion;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.util.regex.Pattern;

/** Removes long completed items from the todo blocks of every page. */
@Service
@RequiredArgsConstructor
@Slf4j
public class TodoCleanupService {

    private static final Pattern TODO_FENCE = Pattern.compile("(```|~~~)[ \\t]*todo");

    private final ConfigService configService;
    private final EditLockService editLockService;

    public void cleanUp(LocalDate today) throws IOException {
        var docs = Path.of(configService.getDocsDirectory());
        if (!Files.isDirectory(docs)) {
            return;
        }
        Files.walkFileTree(docs, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
                return !folder.equals(docs) && folder.getFileName().toString().startsWith(".")
                        ? FileVisitResult.SKIP_SUBTREE
                        : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (file.getFileName().toString().endsWith(".md")) {
                    cleanUp(file, docs.relativize(file).toString().replace('\\', '/'), today);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
                log.warn("Not cleaning up todos in {}: it cannot be read", file, e);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void cleanUp(Path file, String page, LocalDate today) {
        synchronized (TodoService.FILE_LOCK) {
            try {
                var markdown = Files.readString(file);
                if (!TODO_FENCE.matcher(markdown).find()) {
                    return;
                }
                if (editLockService.isLocked(page)) {
                    log.info("Not cleaning up todos in {}: it is open in the editor", page);
                    return;
                }
                var result = TodoCompletion.dateAndExpire(markdown, today);
                result.problems().forEach(problem -> log.warn("{}: {}", page, problem));
                if (!result.markdown().equals(markdown)) {
                    Files.writeString(file, result.markdown());
                    result.removed().forEach(summary ->
                            log.info("Deleted the completed todo '{}' from {}", summary, page));
                }
            } catch (IOException e) {
                log.warn("Not cleaning up todos in {}", page, e);
            }
        }
    }
}
