package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.BinaryFinder.Binaries;
import com.metopsis.core.FakeTool.Behaviour;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

@Timeout(60)
class VersionCheckTest {

    private static final Path EXECUTABLE = Path.of("ffmpeg");

    @ParameterizedTest
    @CsvSource({
        "9.1-essentials_build-www.gyan.dev, 9, 1",
        "6.1.1-3ubuntu5, 6, 1",
        "n7.1.1, 7, 1",
        "7.0, 7, 0",
        "10.12.3, 10, 12",
        "5.1.6-0+deb12u1, 5, 1"
    })
    void readsReleases(String text, int major, int minor) {
        assertThat(Version.parse(text)).contains(new Version(major, minor));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2024-12-19-git-494c961379-full_build", "N-118193-g5f38c82536", "git-2020-01-01", "", "9"})
    void doesNotTakeOtherBuildsForReleases(String text) {
        assertThat(Version.parse(text)).isEmpty();
    }

    @Test
    void acceptsTheOldestSupportedReleaseAndLaterOnes() {
        assertThat(VersionCheck.accept(EXECUTABLE, "6.1.1-3ubuntu5")).isEqualTo("6.1.1-3ubuntu5");
        assertThat(VersionCheck.accept(EXECUTABLE, "7.0")).isEqualTo("7.0");
        assertThat(VersionCheck.accept(EXECUTABLE, "10.0")).isEqualTo("10.0");
    }

    @Test
    void acceptsABuildWithoutAReleaseNumber() {
        String version = "N-118193-g5f38c82536";

        String log = CapturedLog.of(() -> assertThat(VersionCheck.accept(EXECUTABLE, version)).isEqualTo(version));

        assertThat(log).contains(version).contains("not a release");
    }

    @ParameterizedTest
    @ValueSource(strings = {"6.0.1", "5.1.6-0+deb12u1", "4.4"})
    void rejectsOlderReleases(String version) {
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> VersionCheck.accept(EXECUTABLE, version))
                .withMessageContaining("version " + version)
                .withMessageContaining("6.1 or later")
                .withMessageContaining("Install a newer FFmpeg");
    }

    @Test
    void findsTheVersionInTheFirstLineOnly() {
        assertThat(Tool.FFPROBE.versionIn("ffprobe version 9.1 Copyright (c)\nbuilt with gcc")).contains("9.1");
        assertThat(Tool.FFMPEG.versionIn("ffprobe version 9.1 Copyright (c)")).isEmpty();
        assertThat(Tool.FFMPEG.versionIn("hello\nffmpeg version 9.1")).isEmpty();
    }

    /** Lets each tool answer with its name and this version. */
    private static String check(String ffmpegVersion, String ffprobeVersion) {
        return VersionCheck.check(new Binaries(EXECUTABLE, Path.of("ffprobe")), executable -> FakeTool.command(
                Behaviour.ECHO,
                executable + " version " + (executable.equals(EXECUTABLE) ? ffmpegVersion : ffprobeVersion)));
    }

    @Test
    void checksBothToolsAndTellsTheVersionOfFFmpeg() {
        assertThat(check("9.1", "7.0")).isEqualTo("9.1");
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> check("9.1", "5.1"))
                .withMessageContaining("ffprobe has version 5.1");
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> check("5.1", "9.1"))
                .withMessageContaining("ffmpeg has version 5.1");
    }

    private static void ask(Duration limit, Behaviour behaviour, String... arguments) {
        VersionCheck.ask(Tool.FFMPEG, EXECUTABLE, FakeTool.command(behaviour, arguments), limit);
    }

    @Test
    void rejectsAToolThatTellsItsVersionButFails() {
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> ask(CapturedProcess.LIMIT, Behaviour.ECHO_AND_FAIL, "ffmpeg version 9.1"))
                .withMessageContaining("exit code 1");
    }

    @Test
    void rejectsAToolThatHangs() {
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> ask(Duration.ofSeconds(1), Behaviour.IGNORE_Q))
                .withMessageContaining("within 1 seconds");
    }

    @Test
    void rejectsAProgramThatIsNotFFmpeg() {
        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> ask(CapturedProcess.LIMIT, Behaviour.ECHO, "java version 25"))
                .withMessageContaining("Check that it is ffmpeg");
    }

    @Test
    void passesOnThatTheThreadWasInterrupted() {
        Thread.currentThread().interrupt();

        assertThatExceptionOfType(FFmpegUnavailableException.class)
                .isThrownBy(() -> ask(CapturedProcess.LIMIT, Behaviour.IGNORE_Q))
                .withMessageContaining("Interrupted");
        assertThat(Thread.interrupted()).isTrue();
    }
}
