package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

class UnixArgumentsTest {

    @Test
    void refusesWhatTheLocaleDoesNotHave() {
        UnixArguments.check(List.of("ffmpeg", "title=Gr\u00fc\u00dfe"), StandardCharsets.UTF_8);
        UnixArguments.check(List.of("ffmpeg", "title=Hello"), StandardCharsets.US_ASCII);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> UnixArguments.check(
                        List.of("ffmpeg", "title=Gr\u00fc\u00dfe"), StandardCharsets.US_ASCII))
                .withMessageContainingAll("\"\u00fc\"", "US-ASCII", "LC_ALL=C.UTF-8")
                .withMessageNotContaining("title");
    }

    /** What Java does with this locale, not only what the check knows of it. */
    @Test
    @EnabledOnOs(OS.LINUX)
    void refusesItInAProgramWithoutALocale() throws IOException {
        ProcessBuilder host = new ProcessBuilder(FakeTool.java(ArgumentEcho.class, List.of()))
                .redirectError(ProcessBuilder.Redirect.INHERIT);
        host.environment().keySet().removeIf(name -> name.startsWith("LC_") || name.equals("LANG"));

        List<String> arrived = host.start().inputReader(StandardCharsets.US_ASCII).lines().toList();

        assertThat(arrived).hasSize(ArgumentPassingTest.DIFFICULT.size())
                .contains("plain|next", ArgumentEcho.REJECTED).noneMatch(line -> line.contains("?"));
    }
}
