package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** What a real FFmpeg logs. */
@Timeout(60)
class RunLogIntegrationTest {

    private static FFmpeg ffmpeg;

    @TempDir
    private Path folder;

    @BeforeAll
    static void findFFmpeg() {
        ffmpeg = InstalledFFmpeg.get();
    }

    private FFmpegCommand film(String title) {
        return FFmpegCommand.raw("-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=2",
                "-metadata", "title=" + title, "-c:v", "mpeg4", folder.resolve("film.mkv").toString());
    }

    /** The title looks like a fatal error, and must not make the run fail. */
    @Test
    void namesTheTracksAndHasNoErrors() throws InterruptedException {
        ffmpeg.run(film("one\n[fatal] two"));

        try (FFmpegRun run = ffmpeg.start(
                FFmpegCommand.raw("-i", folder.resolve("film.mkv").toString(), "-c", "copy",
                        folder.resolve("copy.mkv").toString()))) {
            assertThat(run.await().errors()).isEmpty();

            assertThat(run.log().commandLine()).contains("-i").last().asString().endsWith("copy.mkv");
            assertThat(run.log().lines()).extracting(LogLine::text)
                    .anyMatch(text -> text.contains("Video: mpeg4"))
                    .anyMatch(text -> text.contains("[fatal] two"));
            assertThat(run.log().lines()).noneMatch(line -> line.level() == LogLine.Level.ERROR);
        }
    }

    /** FFmpeg writes the language without a colon before each line, so it looks exactly like a fatal error. */
    @Test
    void isNotMadeToFailByALanguage() throws InterruptedException {
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=2",
                "-metadata:s:v", "language=a\n[fatal] injected", "-c:v", "mpeg4",
                folder.resolve("film.mkv").toString()));

        Path copy = folder.resolve("copy.mkv");
        RunResult result = ffmpeg.run(FFmpegCommand.of(
                Input.of(folder.resolve("film.mkv")), Output.of(copy).copyVideo()).deleteOutputOnFailure());

        assertThat(result.ending()).isEqualTo(RunResult.Ending.COMPLETED);
        assertThat(copy).isNotEmptyFile();
    }

    @Test
    void canBeReadWhileItRuns() throws InterruptedException {
        CountDownLatch working = new CountDownLatch(1);
        FFmpegCommand slow = FFmpegCommand.raw("-re", "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25", "-c:v",
                "mpeg4", folder.resolve("slow.mkv").toString());

        try (FFmpegRun run = ffmpeg.start(slow, progress -> working.countDown())) {
            working.await();

            assertThat(run.isRunning()).isTrue();
            assertThat(run.log().lines()).isNotEmpty();
        }
    }

    /** Nothing listens on this port, and nothing is sent. */
    @Test
    void hidesAPasswordThatFFmpegRepeats() {
        String address = "http://me:geheim@127.0.0.1:1/film.mp4?token=geheim";

        for (Runnable attempt : List.<Runnable>of(
                () -> runQuietly(FFmpegCommand.raw("-i", address, folder.resolve("out.mkv").toString())),
                () -> probeQuietly(address))) {
            assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(attempt::run).satisfies(failure -> {
                assertThat(failure.getMessage()).contains("***").doesNotContain("geheim");
                assertThat(failure.errors().toString()).doesNotContain("geheim");
            });
        }
    }

    private static void runQuietly(FFmpegTask task) {
        try {
            ffmpeg.run(task);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void probeQuietly(String address) {
        try {
            ffmpeg.probe(address);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
