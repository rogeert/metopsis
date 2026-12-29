package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Measures what the filters do. */
class AudioFilterIntegrationTest {

    private static final Pattern LOUDNESS = Pattern.compile("I:\\s+(-?[\\d.]+) LUFS");

    @TempDir
    static Path folder;

    private static FFmpeg ffmpeg;

    @BeforeAll
    static void findFFmpegAndMakeAQuietSound() throws IOException, InterruptedException {
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(folder, "-f", "lavfi", "-i", "sine=f=440:d=10,volume=-20dB", "quiet.wav");
    }

    private static double loudness(Path file) throws InterruptedException {
        try (FFmpegRun run = ffmpeg.start(FFmpegCommand.raw(
                "-i", file.toString(), "-af", "ebur128", "-f", "null", "-"))) {
            run.await();
            List<Double> all = run.log().lines().stream().map(LogLine::text).flatMap(
                    line -> LOUDNESS.matcher(line).results()).map((MatchResult found) -> found.group(1))
                    .map(Double::valueOf).toList();
            return all.getLast();
        }
    }

    private Path filtered(String name, AudioFilter filter) throws InterruptedException {
        Path target = folder.resolve(name);
        ffmpeg.run(FFmpegCommand.of(
                Input.of(folder.resolve("quiet.wav")),
                Output.of(target).audioCodec(AudioCodec.FLAC).audioFilter(filter)));
        return target;
    }

    @Test
    void makesAQuietRecordingAsLoudAsAsked() throws InterruptedException {
        assertThat(loudness(folder.resolve("quiet.wav"))).isLessThan(-35);

        Path target = filtered("normal.flac", AudioFilter.normalizeLoudness());

        assertThat(loudness(target)).isCloseTo(-16, within(1.0));
        assertThat(ffmpeg.probe(target).audioStreams().getFirst().sampleRate()).isEqualTo(48_000);
        assertThat(loudness(filtered("quieter.flac", AudioFilter.normalizeLoudness(-23)))).isCloseTo(-23, within(1.0));
    }

    @Test
    void changesTheVolume() throws InterruptedException {
        double before = loudness(folder.resolve("quiet.wav"));

        assertThat(loudness(filtered("louder.flac", AudioFilter.volume(12)))).isCloseTo(before + 12, within(0.5));
    }

    @Test
    void fades() throws InterruptedException {
        Path target = filtered("faded.flac", AudioFilter.fadeOut(Duration.ofSeconds(2), Duration.ofSeconds(1)));

        Path end = folder.resolve("end.flac");
        ffmpeg.run(FFmpegCommand.of(
                Input.of(target).startAt(Duration.ofSeconds(4)), Output.of(end).audioCodec(AudioCodec.FLAC)));
        assertThat(loudness(end)).isEqualTo(-70);
        assertThat(loudness(filtered("in.flac", AudioFilter.fadeIn(Duration.ofSeconds(8)))))
                .isLessThan(loudness(folder.resolve("quiet.wav")));
    }
}
