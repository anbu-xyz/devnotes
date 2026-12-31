package uk.anbu.devnotes.scheduled;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uk.anbu.devnotes.service.TodoCleanupService;

import java.io.IOException;
import java.time.LocalDate;

@Component
@RequiredArgsConstructor
@Slf4j
public class TodoCleanupTask {

    private final TodoCleanupService todoCleanupService;

    @Scheduled(initialDelay = 1000 * 60, fixedDelay = 1000 * 60 * 60 * 24)
    public void cleanUpTodos() {
        try {
            todoCleanupService.cleanUp(LocalDate.now());
        } catch (IOException e) {
            log.error("Could not clean up completed todos", e);
        }
    }
}
