package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.RunResult.Ending;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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
}
