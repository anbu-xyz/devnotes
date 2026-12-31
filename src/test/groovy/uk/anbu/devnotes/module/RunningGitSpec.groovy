package uk.anbu.devnotes.module

import spock.lang.IgnoreIf
import spock.lang.Specification

import java.nio.file.Path

class RunningGitSpec extends Specification {

    List<List<String>> asked = []

    private RunningGit running(List<String> commands, String wslAnswer = "checked\n") {
        new RunningGit({ commands }, { distribution, script, path ->
            asked << [distribution, path]
            wslAnswer
        })
    }

    def "#command on this machine #counts"() {
        expect:
        running([command]).using(Path.of("docs")).isPresent() == found
        asked.empty

        where:
        command              | found | counts
        "/usr/bin/git"       | true  | "counts"
        "C:\\Git\\GIT.EXE"   | true  | "counts"
        "/usr/bin/gitk"      | false | "does not count"
        "/opt/git/bin/bash"  | false | "does not count"
    }

    // only Windows reads these as network paths, but the text is what is looked at
    @IgnoreIf({ !os.windows })
    def "a folder in WSL is also checked inside #distribution"() {
        when:
        def found = running([], answer).using(Path.of(folder))

        then:
        asked == [[distribution, path]]
        found.orElse(null) == user

        where:
        folder                                  | distribution   | path              | answer                   | user
        '\\\\wsl.localhost\\Ubuntu\\home\\docs' | "Ubuntu"       | "/home/docs"      | "checked\n"              | null
        '\\\\wsl$\\Ubuntu-24.04\\srv\\my docs'  | "Ubuntu-24.04" | "/srv/my docs"    | "git 12 here\nchecked\n" | "git 12 here"
    }

    @IgnoreIf({ !os.windows })
    def "an answer that is not complete is a failed check"() {
        when:
        running([], answer).using(Path.of('\\\\wsl.localhost\\Ubuntu\\docs'))

        then:
        thrown(IOException)

        where:
        answer << ["", "There is no distribution with the supplied name."]
    }

    def "the processes of this machine can be listed"() {
        when:
        new RunningGit().using(Path.of("docs"))

        then:
        noExceptionThrown()
    }
}
