package uk.anbu.devnotes.service

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.errors.TransportException
import spock.lang.Specification
import spock.lang.TempDir
import uk.anbu.devnotes.module.RunningGit

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.time.Duration
import java.time.Instant

class GitServiceSpec extends Specification {

    @TempDir
    Path tempDir

    Path docs
    ConfigService config
    String sshKey = null
    List<String> processes = []
    int checks = 0
    RunningGit runningGit = new RunningGit({ checks++; processes }, { d, s, a -> throw new IOException("no WSL") })

    private Path lock(Duration age) {
        def lock = Files.writeString(docs.resolve(".git/index.lock"), "")
        Files.setLastModifiedTime(lock, FileTime.from(Instant.now() - age))
        lock
    }

    private Path marker(String content, Duration age) {
        def marker = Files.writeString(docs.resolve(".git/devnotes-autocommit"), content)
        Files.setLastModifiedTime(marker, FileTime.from(Instant.now() - age))
        marker
    }

    def setup() {
        docs = Files.createDirectory(tempDir.resolve("docs"))
        config = Stub(ConfigService) {
            getDocsDirectory() >> { docs.toString() }
            getSshKey() >> { Optional.ofNullable(sshKey) }
        }
    }

    private Git repository() {
        def git = Git.init().setDirectory(docs.toFile()).call()
        def settings = git.repository.config
        settings.setString("user", null, "name", "test")
        settings.setString("user", null, "email", "test@example.com")
        settings.setBoolean("commit", null, "gpgsign", false)
        settings.save()
        git
    }

    private void write(String name, String content) {
        Files.writeString(docs.resolve(name), content)
    }

    private boolean commit() {
        new GitService(config, runningGit).commitAndPushChanges()
    }

    private static List<String> messages(Git git) {
        git.log().call().collect { it.fullMessage }
    }

    private void addRemote(Git git, String url) {
        git.remoteAdd().setName("origin").setUri(new org.eclipse.jgit.transport.URIish(url)).call()
        def settings = git.repository.config
        def branch = git.repository.branch
        settings.setString("branch", branch, "remote", "origin")
        settings.setString("branch", branch, "merge", "refs/heads/$branch")
        settings.save()
    }

    private Path generateKey(Path file) {
        Files.createDirectories(file.parent)
        def pair = KeyPair.genKeyPair(new JSch(), KeyPair.RSA, 2048)
        pair.writePrivateKey(file.toString())
        file
    }

    def "a lock of #minutes minutes is #outcome"() {
        given:
        def git = repository()
        write("a.md", "a")
        def lock = lock(Duration.ofMinutes(minutes))

        expect:
        commit() == committed
        Files.exists(lock) == !committed
        !Files.exists(docs.resolve(".git/devnotes-autocommit"))

        cleanup:
        git.close()

        where:
        minutes | committed | outcome
        29      | false     | "kept, and nothing committed"
        31      | true      | "removed before committing"
    }

    def "an old lock is removed even when there is nothing to commit"() {
        given:
        def git = repository()
        write("a.md", "a")
        commit()
        def lock = lock(Duration.ofHours(1))

        expect:
        !commit()
        !Files.exists(lock)

        cleanup:
        git.close()
    }

    def "a new lock left by the app's own stopped commit is removed at once"() {
        given:
        def git = repository()
        write("a.md", "a")
        marker("999999999 2020-01-01T00:00:00Z", Duration.ofMinutes(3))
        def lock = lock(Duration.ofMinutes(2))

        expect:
        commit()
        !Files.exists(lock)

        cleanup:
        git.close()
    }

    def "a new lock is kept when #why"() {
        given:
        def git = repository()
        write("a.md", "a")
        def app = ProcessHandle.current()
        def running = "${app.pid()} ${app.info().startInstant().get()}"
        marker(content == "running" ? running : content, Duration.ofMinutes(markerAge))
        def lock = lock(Duration.ofMinutes(2))

        expect:
        !commit()
        Files.exists(lock)

        cleanup:
        git.close()

        where:
        why                                   | content          | markerAge
        "the marking app is still running"    | "running"        | 3
        "it is newer than the app's commit"   | "999999999 x"    | 20
        "it is older than the app's commit"   | "999999999 x"    | 1
    }

    def "a marker that cannot be understood does not stop an old lock being removed"() {
        given:
        def git = repository()
        write("a.md", "a")
        marker("garbage", Duration.ofHours(2))
        def lock = lock(Duration.ofHours(1))

        expect:
        commit()
        !Files.exists(lock)

        cleanup:
        git.close()
    }

    def "an old lock is kept while a git command is running"() {
        given:
        def git = repository()
        write("a.md", "a")
        def lock = lock(Duration.ofHours(1))
        processes = ["C:\\Program Files\\Git\\cmd\\git.exe"]

        expect:
        !commit()
        Files.exists(lock)

        cleanup:
        git.close()
    }

    def "an old lock is kept when running commands cannot be checked"() {
        given:
        def git = repository()
        write("a.md", "a")
        def lock = lock(Duration.ofHours(1))
        runningGit = Stub(RunningGit) { using(_) >> { throw new IOException("boom") } }

        expect:
        !commit()
        Files.exists(lock)

        cleanup:
        git.close()
    }

    def "running commands are not looked for without a stale lock"() {
        given:
        def git = repository()
        write("a.md", "a")

        expect:
        commit()
        checks == 0

        cleanup:
        git.close()
    }

    def "does nothing outside a Git repository"() {
        given:
        write("a.md", "a")

        expect:
        !commit()
    }

    def "does nothing when there are no changes"() {
        given:
        def git = repository()
        write("a.md", "a")
        commit()

        expect:
        !commit()
        messages(git).size() == 1

        cleanup:
        git.close()
    }

    def "commits new, changed and deleted files and names them in the message"() {
        given:
        def git = repository()
        write("changed.md", "1")
        write("deleted.md", "1")
        commit()

        when:
        write("changed.md", "2")
        write("new.md", "1")
        Files.delete(docs.resolve("deleted.md"))

        then:
        commit()
        git.status().call().clean
        ["changed.md", "new.md", "deleted.md"].every { messages(git)[0].contains(it) }

        cleanup:
        git.close()
    }

    def "pushes to a remote that is not SSH"() {
        given:
        def bare = Git.init().setBare(true).setDirectory(tempDir.resolve("remote.git").toFile()).call()
        def git = repository()
        addRemote(git, tempDir.resolve("remote.git").toUri().toString())
        write("a.md", "a")

        when:
        commit()

        then:
        bare.repository.resolve("HEAD") == git.repository.resolve("HEAD")

        cleanup:
        git?.close()
        bare?.close()
    }

    def "an unreachable SSH remote is reported and the commit is kept, using the configured key"() {
        given:
        sshKey = generateKey(tempDir.resolve("keys/configured")).toString()
        def git = repository()
        addRemote(git, "ssh://git@127.0.0.1:1/notes.git")
        write("a.md", "a")

        when:
        commit()

        then:
        thrown(TransportException)
        messages(git).size() == 1

        cleanup:
        git.close()
    }

    def "without a configured key the default key is used: #keyName"() {
        given:
        def home = tempDir.resolve("home")
        generateKey(home.resolve(".ssh/$keyName"))
        def originalHome = System.getProperty("user.home")
        def git = repository()
        addRemote(git, "ssh://git@127.0.0.1:1/notes.git")
        write("a.md", "a")
        System.setProperty("user.home", home.toString())

        when:
        commit()

        then:
        thrown(TransportException)

        cleanup:
        System.setProperty("user.home", originalHome)
        git.close()

        where:
        keyName << ["id_rsa", "id_rsa.jsch"]
    }
}
