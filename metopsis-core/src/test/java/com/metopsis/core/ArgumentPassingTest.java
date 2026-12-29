package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/** Checks what really arrives in another process. */
@Timeout(60)
class ArgumentPassingTest {

    static final List<String> DIFFICULT = List.of(
            "plain", "a b", "say \"hi\" now", "a\"b", "\"quoted\"", "\"a\" b \"c\"", "end\\", "a b\\", "q\" end\\",
            "back\\\"slash", "\"", "Gr\u00fc\u00dfe", "x=\"a b\":y='c'", "a&b|c^d");

    @Test
    void passesDifficultArgumentsOnUnchanged() throws IOException {
        TestSystem.requireNamesWithAnyLetters();
        assertThat(echo(List.of()))
                .containsExactlyElementsOf(DIFFICULT.stream().map(a -> a + "|next").toList());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void passesThemOnInJavasStrictModeOrRejectsThem() throws IOException {
        List<String> expected = DIFFICULT.stream()
                .map(a -> hasOuterQuotes(a) ? ArgumentEcho.REJECTED : a + "|next")
                .toList();

        assertThat(echo(List.of("-Djdk.lang.Process.allowAmbiguousCommands=false")))
                .containsExactlyElementsOf(expected);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void saysThatACommandIsTooLongForWindows() {
        assertThat(WindowsArguments.prepare(List.of("ffmpeg", "x".repeat(32_759)))).hasSize(2);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> WindowsArguments.prepare(List.of("ffmpeg", "x".repeat(32_760))))
                .withMessageContaining("Windows accepts at most 32766");
    }

    private static boolean hasOuterQuotes(String argument) {
        return argument.length() > 1 && argument.startsWith("\"") && argument.endsWith("\"");
    }

    private static List<String> echo(List<String> jvmOptions) throws IOException {
        Process host = new ProcessBuilder(FakeTool.java(ArgumentEcho.class, jvmOptions))
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        return host.inputReader(StandardCharsets.UTF_8).lines().toList();
    }
}
