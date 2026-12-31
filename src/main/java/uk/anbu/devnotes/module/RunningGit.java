package uk.anbu.devnotes.module;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Looks for a {@code git} command that may be working in a folder. */
@Component
public class RunningGit {

    /** Runs a shell script, with one argument, in a WSL distribution. */
    public interface WslShell {
        String run(String distribution, String script, String argument) throws IOException;
    }

    private static final Pattern WSL_FOLDER =
            Pattern.compile("(?i)^[\\\\/]{2}(?:wsl\\.localhost|wsl\\$)[\\\\/]+([^\\\\/]+)(.*)$");

    // prints a line for each git in the folder, or in an unknown one, then "checked"
    private static final String SCRIPT = """
            root=$(readlink -f -- "$1") || exit 3
            [ -d "$root" ] || exit 3
            for p in /proc/[0-9]*; do
              [ "$(cat "$p/comm" 2>/dev/null)" = git ] || continue
              tr '\\0' ' ' < "$p/cmdline" 2>/dev/null | grep -q 'fsmonitor--daemon' && continue
              cwd=$(readlink "$p/cwd" 2>/dev/null)
              case "$cwd" in
                "") [ -d "$p" ] && echo "git process ${p#/proc/} in WSL, whose folder cannot be read" ;;
                "$root"|"$root"/*) echo "git process ${p#/proc/} in WSL, working in $cwd" ;;
              esac
            done
            echo checked
            """;

    private final Supplier<List<String>> commands;
    private final WslShell wsl;

    @Autowired
    public RunningGit() {
        this(() -> ProcessHandle.allProcesses().flatMap(process -> process.info().command().stream()).toList(),
                RunningGit::runInWsl);
    }

    public RunningGit(Supplier<List<String>> commands, WslShell wsl) {
        this.commands = commands;
        this.wsl = wsl;
    }

    /**
     * Describes a {@code git} that may be using the folder. A process on this machine counts wherever it
     * works, as its folder cannot be read. One inside WSL counts when it works in the folder.
     *
     * @throws IOException when it cannot be told whether there is one
     */
    public Optional<String> using(Path folder) throws IOException {
        var local = commands.get().stream()
                .filter(RunningGit::isGit)
                .findFirst();
        if (local.isPresent()) {
            return Optional.of(local.get() + " is running");
        }
        var inWsl = WSL_FOLDER.matcher(folder.toString());
        if (!inWsl.matches()) {
            return Optional.empty();
        }
        var path = inWsl.group(2).replace('\\', '/');
        var lines = wsl.run(inWsl.group(1), SCRIPT, path.isEmpty() ? "/" : path).strip().lines().toList();
        if (lines.isEmpty() || !lines.getLast().equals("checked")) {
            throw new IOException("WSL could not be asked about git: " + String.join(" ", lines));
        }
        return lines.size() > 1 ? Optional.of(lines.getFirst()) : Optional.empty();
    }

    private static boolean isGit(String command) {
        var name = command.substring(Math.max(command.lastIndexOf('/'), command.lastIndexOf('\\')) + 1)
                .toLowerCase(Locale.ROOT);
        return name.equals("git") || name.equals("git.exe");
    }

    private static String runInWsl(String distribution, String script, String argument) throws IOException {
        // the script goes in on stdin, which needs no quoting
        var process = new ProcessBuilder("wsl.exe", "-d", distribution, "-e", "sh", "-s", "--", argument)
                .redirectErrorStream(true)
                .start();
        try {
            try (var stdin = process.getOutputStream()) {
                stdin.write(script.getBytes(StandardCharsets.UTF_8));
            }
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                throw new IOException("wsl.exe did not answer");
            }
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while asking WSL", e);
        } finally {
            process.destroyForcibly();
        }
    }
}
