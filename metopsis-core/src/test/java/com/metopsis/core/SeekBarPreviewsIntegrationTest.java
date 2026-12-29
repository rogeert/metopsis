package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.RunResult.Ending;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Makes previews with the installed FFmpeg, and looks at the pictures. */
@Timeout(120)
class SeekBarPreviewsIntegrationTest {

    private static final int BRIGHT = 180;

    private static FFmpeg ffmpeg;

    /** Black, and white from 4 to 6 seconds. Has a key frame in every second. */
    @TempDir
    private static Path films;

    @TempDir
    private Path results;

    @BeforeAll
    static void makeFilms() throws Exception {
        TestSystem.requireNamesWithAnyLetters();
        ffmpeg = InstalledFFmpeg.get();
        String flash = "color=black:s=320x180:r=10:d=8.5,drawbox=c=white:t=fill:enable='between(t,4,5.95)'";
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", flash, "-f", "lavfi", "-i", "sine=d=12", "-c:v", "libx264",
                "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-g", "10", "-c:a", "aac", "film.mp4");
        InstalledFFmpeg.generate(films, "-i", "film.mp4", "-c", "copy", "film.ts");
        InstalledFFmpeg.generate(films, "-i", "film.mp4", "-c:v", "libx264", "-g", "1000", "-sc_threshold", "0",
                "-c:a", "copy", "screen.mp4");
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "testsrc2=s=64x36:r=5:d=104", "-c:v", "libx264", "-g", "5",
                "long.mp4");
    }

    private SeekBarPreviews previewsOf(String film) throws InterruptedException {
        return SeekBarPreviews.of(ffmpeg.probe(films.resolve(film)), folder()).interval(Duration.ofSeconds(1));
    }

    /** With signs that FFmpeg could read as a number. */
    private Path folder() {
        return results.resolve("it's 100%d ü");
    }

    private List<String> files() throws IOException {
        try (Stream<Path> files = Files.list(folder())) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    /** Which previews of 12 are white. */
    private List<Integer> whiteOnes() throws IOException {
        BufferedImage sheet = ImageIO.read(folder().resolve("sheet-001.jpg").toFile());
        assertThat(sheet.getWidth()).isEqualTo(1600);
        assertThat(sheet.getHeight()).isEqualTo(180);
        return Stream.iterate(0, picture -> picture < 12, picture -> picture + 1)
                .filter(picture -> (sheet.getRGB(picture % 10 * 160 + 80, picture / 10 * 90 + 45) & 0xFF) > BRIGHT)
                .toList();
    }

    @Test
    void showsWhatIsInTheFilm() throws Exception {
        for (String film : List.of("film.mp4", "film.ts")) {
            RunResult result = ffmpeg.run(previewsOf(film).overwrite());

            assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
            assertThat(result.lastProgress().flatMap(Progress::length)).isEmpty();
            assertThat(files()).containsExactly("previews.vtt", "sheet-001.jpg");
            assertThat(whiteOnes()).as(film).containsExactly(4, 5);
            assertThat(folder().resolve("previews.vtt")).content().contains("sheet-001.jpg#xywh=160,90,160,90");
        }
    }

    @Test
    void readsEveryPictureOfAFilmWithFewKeyFrames() throws Exception {
        ffmpeg.run(previewsOf("screen.mp4"));
        assertThat(whiteOnes()).isEmpty();

        ffmpeg.run(previewsOf("screen.mp4").exact().overwrite());
        assertThat(whiteOnes()).containsExactly(4, 5);
    }

    @Test
    void makesSeveralSheets() throws Exception {
        SeekBarPreviews previews = previewsOf("long.mp4");

        ffmpeg.run(previews);

        assertThat(files()).containsExactly("previews.vtt", "sheet-001.jpg", "sheet-002.jpg");
        assertThat(ImageIO.read(folder().resolve("sheet-002.jpg").toFile()).getWidth()).isEqualTo(640);
        assertThat(previews.webVtt()).content().contains(
                "00:01:43.000 --> 00:01:44.000\nsheet-002.jpg#xywh=192,0,64,36");
    }

    @Test
    void keepsWhatItDidNotMake() throws Exception {
        ffmpeg.run(previewsOf("film.mp4"));
        refuses(previewsOf("film.mp4"), "isn't empty");
        Files.writeString(folder().resolve("mine.txt"), "mine");
        refuses(previewsOf("film.mp4").overwrite(), "mine.txt");

        assertThat(files()).containsExactly("mine.txt", "previews.vtt", "sheet-001.jpg");
    }

    @Test
    void refusesAFolderThatIsInUseOrCannotBeMade() throws Exception {
        Files.createDirectory(folder());
        try (FolderLock _ = FolderLock.take(folder())) {
            refuses(previewsOf("film.mp4"), "Another run is writing");
        }
        MediaInfo film = ffmpeg.probe(films.resolve("film.mp4"));
        refuses(SeekBarPreviews.of(film, folder().resolve("none").resolve("previews")), "Make that first");
        Files.writeString(results.resolve("file"), "");
        refuses(SeekBarPreviews.of(film, results.resolve("file")), "is a file");
    }

    private static void refuses(SeekBarPreviews previews, String reason) {
        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.start(previews))
                .withMessageContaining(reason);
    }

    @Test
    void leavesNothingAfterAFailure() throws Exception {
        Path damaged = results.resolve("film.mp4");
        Files.copy(films.resolve("film.mp4"), damaged);
        SeekBarPreviews previews = SeekBarPreviews.of(ffmpeg.probe(damaged), folder()).deleteOutputOnFailure();
        Files.writeString(damaged, "no film");

        assertThatExceptionOfType(FFmpegFailedException.class).isThrownBy(() -> ffmpeg.run(previews));

        assertThat(files()).isEmpty();
    }

    @Test
    void isNotCompleteAfterAStop() throws Exception {
        Path file = films.resolve("long.mp4");
        MediaInfo known = ffmpeg.probe(file);
        MediaInfo film = new MediaInfo(
                Input.of(file).option("-re"), known.formatName(), known.duration(), known.sizeBytes(),
                known.bitRate(), known.streams(), known.chapters(), known.tags(), known.properties(), known.rawJson());

        try (FFmpegRun run = ffmpeg.start(SeekBarPreviews.of(film, folder()))) {
            run.stop();
            assertThat(run.await().ending()).isNotEqualTo(Ending.COMPLETED);
        }

        assertThat(files()).doesNotContain("previews.vtt", "metopsis.lock");
    }
}
