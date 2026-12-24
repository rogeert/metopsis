package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** What real runs that fail leave behind. */
@Timeout(60)
class CleanupIntegrationTest {

    private static final String MINE = "mine";

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    /** Its second half is missing. */
    private static Path cut;

    @TempDir
    private Path folder;

    @BeforeAll
    static void makeFilms() throws InterruptedException, IOException {
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=20", "-c:v", "mpeg4", "film.mkv");
        InstalledFFmpeg.generate(films, "-i", films.resolve("film.mkv").toString(), "-c", "copy",
                "-movflags", "+faststart", "film.mp4");
        byte[] bytes = Files.readAllBytes(films.resolve("film.mp4"));
        cut = Files.write(films.resolve("cut.mp4"), Arrays.copyOf(bytes, bytes.length / 2));
    }

    private FFmpegCommand failingHalfway(Path target) {
        return FFmpegCommand.of(Input.of(cut), Output.of(target).option("-c:v", "mpeg2video")).option("-xerror");
    }

    private static void fails(FFmpegTask task) {
        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.run(task));
    }

    @Test
    void canRunAgainAfterAFailure() {
        Path target = folder.resolve("film.mkv");
        FFmpegCommand command = failingHalfway(target);

        for (int i = 0; i < 2; i++) {
            assertThatExceptionOfType(FFmpegFailedException.class)
                    .isThrownBy(() -> ffmpeg.run(command.deleteOutputOnFailure()))
                    .satisfies(failure -> assertThat(failure.exitCode()).isPresent());
            assertThat(target).doesNotExist();
        }
        fails(command);
        assertThat(target).isNotEmptyFile();
    }

    @Test
    void keepsAFileThatWasThereBefore() throws IOException {
        Path target = Files.writeString(folder.resolve("film.mkv"), MINE);

        fails(failingHalfway(target).deleteOutputOnFailure());

        assertThat(target).hasContent(MINE);
    }

    /** The next run replaces it, as the caller allowed. */
    @Test
    void keepsTheFileOfACommandThatOverwrites() throws IOException {
        Path target = Files.writeString(folder.resolve("film.mkv"), MINE);

        fails(failingHalfway(target).overwrite().deleteOutputOnFailure());

        assertThat(target).isNotEmptyFile();
    }

    @Test
    void keepsTheFileOfARunThatWasStopped() throws InterruptedException {
        Path target = folder.resolve("film.mkv");
        CountDownLatch working = new CountDownLatch(2);
        FFmpegCommand slow = FFmpegCommand.of(
                Input.of(films.resolve("film.mkv")).option("-re"), Output.of(target).copyVideo());

        try (FFmpegRun run = ffmpeg.start(slow.deleteOutputOnFailure(), progress -> working.countDown())) {
            working.await();
            run.stop();
            assertThat(run.await().ending()).isEqualTo(Ending.STOPPED);
        }

        assertThat(target).isNotEmptyFile();
    }

    /** The film has no sound, so FFmpeg fails when the folders of the package are there already. */
    @Test
    void emptiesTheFolderOfAPackage() throws InterruptedException, IOException {
        Path film = films.resolve("film.mkv");
        MediaInfo wrong = Films.info(Films.video(0, 128, 72), Films.audio(1, 2, Map.of()));
        HlsPackage hls = HlsPackage.of(Input.of(film), wrong, folder.resolve("stream"));

        fails(hls);
        assertThat(folder.resolve("stream")).isNotEmptyDirectory();
        fails(hls.overwrite().deleteOutputOnFailure());
        assertThat(folder.resolve("stream")).isNotEmptyDirectory();

        HlsPackage again = HlsPackage.of(Input.of(film), wrong, folder.resolve("other")).deleteOutputOnFailure();
        fails(again);
        assertThat(folder.resolve("other")).isEmptyDirectory();

        ffmpeg.run(HlsPackage.of(ffmpeg.probe(film), folder.resolve("other")).deleteOutputOnFailure());
        assertThat(folder.resolve("other").resolve("master.m3u8")).isRegularFile();
    }

    @Test
    void leavesNothingInOwnFolders() throws InterruptedException {
        Path film = films.resolve("film.mkv");
        MediaInfo wrong = Films.info(Films.video(0, 128, 72), Films.audio(1, 2, Map.of()));

        fails(HlsPackage.of(Input.of(film), wrong, folder.resolve("own"))
                .videoFolders("a/b/{quality}").audioFolders("a/sound")
                .deleteOutputOnFailure());

        assertThat(folder.resolve("own")).isEmptyDirectory();
    }
}
