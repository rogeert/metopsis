package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.RunResult.Ending;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Runs the recipes with the installed FFmpeg, and looks at what they made. */
@Timeout(120)
class RecipesIntegrationTest {

    /** Encoders add a few milliseconds, FFmpeg 6.1 more than 9.1. */
    private static final Duration TOLERANCE = Duration.ofMillis(100);

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path folder;

    @BeforeAll
    static void makeFilms() throws Exception {
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=4", "-f", "lavfi", "-i", "sine=d=4:r=48000",
                "-f", "lavfi", "-i", "anoisesrc=d=4:r=48000", "-map", "0", "-map", "1", "-map", "2",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-c:a", "aac",
                "-ac:a:0", "2", "-filter:a:1", "pan=5.1(side)|c0=c0|c1=c0|c2=c0|c3=c0|c4=c0|c5=c0",
                "-disposition:a:0", "0", "-disposition:a:1", "default", "-metadata", "title=Holiday", "film.mkv");
        for (String ending : List.of(".mp4", ".mkv", ".ts")) {
            InstalledFFmpeg.generate(films,
                    "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=5", "-f", "lavfi", "-i", "sine=d=10:r=48000",
                    "-c:v", "libx264", "-g", "50", "-pix_fmt", "yuv420p", "-c:a", "aac", "long-sound" + ending);
        }
        InstalledFFmpeg.generate(films, "-display_rotation", "90", "-i", "long-sound.mp4", "-c", "copy", "upright.mp4");
    }

    private static MediaInfo film(String name) throws InterruptedException {
        return ffmpeg.probe(films.resolve(name));
    }

    /** With the signs that people use in names. */
    private Path in(String name) throws Exception {
        return Files.createDirectories(folder.resolve("it's 100% ü 你")).resolve(name);
    }

    private static void assertLasts(Duration expected, MediaInfo info) {
        assertThat(info.duration().orElseThrow()).isBetween(expected.minus(TOLERANCE), expected.plus(TOLERANCE));
    }

    @ParameterizedTest
    @CsvSource({"s.m4a, aac, 6", "s.mp3, mp3, 2", "s.opus, opus, 2", "s.flac, flac, 6", "s.wav, pcm_s16le, 6"})
    void takesTheSoundOutOfAFilm(String name, String codec, int channels) throws Exception {
        Path target = in(name);

        RunResult result = ffmpeg.run(Recipes.audioOnly(film("film.mkv"), target));

        assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
        MediaInfo info = ffmpeg.probe(target);
        assertThat(info.streams()).singleElement().isInstanceOfSatisfying(AudioStream.class, sound -> {
            assertThat(sound.codecName()).contains(codec);
            assertThat(sound.channels()).isEqualTo(channels);
        });
        assertLasts(Duration.ofSeconds(4), info);
    }

    /** 1 if the picture is the one at this time in the film, and less the more it differs. */
    private double likeness(Path picture, String film, Duration at) throws Exception {
        Path log = folder.resolve("likeness.txt");
        // The frame is counted, so that it doesn't depend on how FFmpeg jumps to a time.
        InstalledFFmpeg.generate(folder,
                "-i", picture.toString(), "-i", films.resolve(film).toString(), "-lavfi",
                "[1:v]select=eq(n\\," + at.toMillis() / 40 + "),scale=320:180[f];[0:v]scale=320:180[p];"
                        + "[p][f]ssim=stats_file=likeness.txt",
                "-frames:v", "1", "-f", "null", "-");
        Matcher all = Pattern.compile("All:([0-9.]+)").matcher(Files.readString(log));
        assertThat(all.find()).isTrue();
        return Double.parseDouble(all.group(1));
    }

    @ParameterizedTest
    @CsvSource({
        "long-sound.mp4, p.jpg", "long-sound.mp4, p.png", "long-sound.mp4, p.webp",
        "long-sound.mkv, p.jpg", "long-sound.ts, p.jpg"
    })
    void makesThePictureOfTheWantedTime(String film, String name) throws Exception {
        Path target = in(name);
        Duration at = Duration.ofMillis(3400);

        ffmpeg.run(Recipes.thumbnail(film(film), at, target));

        assertThat(likeness(target, film, at)).isGreaterThan(0.95);
        assertThat(likeness(target, film, at.plusMillis(200))).isLessThan(0.95);
    }

    @ParameterizedTest
    @ValueSource(strings = {"long-sound.mp4", "long-sound.mkv", "long-sound.ts"})
    void spreadsPicturesOverThePictureAndNotTheSound(String film) throws Exception {
        Path target = in("p.jpg");

        ffmpeg.run(Recipes.thumbnails(film(film), 12, 160, target));

        assertThat(Recipes.thumbnailFiles(12, target)).allSatisfy(file -> {
            VideoStream picture = ffmpeg.probe(file).videoStreams().getFirst();
            assertThat(List.of(picture.width(), picture.height())).containsExactly(160, 90);
        });
        assertThat(target).doesNotExist();
    }

    @Test
    void turnsAFilmFromAPhone() throws Exception {
        Path target = in("p.png");

        ffmpeg.run(Recipes.thumbnail(film("upright.mp4"), target));

        VideoStream picture = ffmpeg.probe(target).videoStreams().getFirst();
        assertThat(List.of(picture.width(), picture.height())).containsExactly(180, 320);
    }

    /** As if ffprobe didn't know that the sound is longer than the picture. */
    @Test
    void saysSoIfThereIsNoPictureAtThatTime() throws Exception {
        MediaInfo film = Films.of(Input.of(films.resolve("long-sound.mkv")), Films.video(0, 320, 180));
        FFmpegCommand command = Recipes.thumbnail(film, Duration.ofSeconds(7), in("p.jpg"));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(command))
                .withMessageContaining("Nothing is there at the wanted time. Choose an earlier one.");
    }
}
