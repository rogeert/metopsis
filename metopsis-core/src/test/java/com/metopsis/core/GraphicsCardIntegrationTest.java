package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.abort;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** With the graphics card of this computer. Skipped if there is none that Metopsis can use. */
@Timeout(120)
class GraphicsCardIntegrationTest {

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path results;

    @BeforeAll
    static void makeFilm() throws Exception {
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(films,
                "-f", "lavfi", "-i", "testsrc2=s=1280x720:r=30:d=14", "-c:v", "libx264", "-preset", "ultrafast",
                "film.mkv");
    }

    @BeforeEach
    void needsACard() throws InterruptedException {
        encoder(VideoCodec.H264);
    }

    private static VideoEncoder encoder(VideoCodec codec) throws InterruptedException {
        try {
            return ffmpeg.graphicsCard(codec);
        } catch (FFmpegFailedException e) {
            return abort("needs a graphics card for " + codec + ": " + e.getMessage());
        }
    }

    @ParameterizedTest
    @EnumSource(names = {"H264", "H265", "AV1"})
    void encodesWithEachCodec(VideoCodec codec) throws Exception {
        Path file = results.resolve("film.mp4");
        ffmpeg.run(FFmpegCommand.of(
                Input.of(films.resolve("film.mkv")), Output.of(file).videoEncoder(encoder(codec)).crf(30)));

        VideoStream video = ffmpeg.probe(file).videoStreams().getFirst();
        assertThat(video.hasCodec(codec)).isTrue();
        assertThat(video.width()).isEqualTo(1280);
    }

    @Test
    void cutsAllSizesOfAPackageAtTheSameTimes() throws Exception {
        Path film = films.resolve("film.mkv");
        ffmpeg.run(HlsPackage.of(film, ffmpeg.probe(film), results.resolve("stream"))
                .videoEncoder(encoder(VideoCodec.H264)));

        for (String size : new String[] {"video/720p", "video/480p", "video/360p"}) {
            String playlist = Files.readString(results.resolve("stream").resolve(size).resolve("index.m3u8"));
            double[] lengths = Pattern.compile("#EXTINF:([0-9.]+)").matcher(playlist).results()
                    .mapToDouble(match -> Double.parseDouble(match.group(1))).toArray();
            assertThat(lengths).as(size).containsExactly(new double[] {6, 6, 2}, within(0.001));
        }
    }

    @ParameterizedTest
    @EnumSource(names = {"H264", "H265", "AV1"})
    void saysWhatToDoIfTheCardCannotEncodeAVideo(VideoCodec codec) throws Exception {
        VideoEncoder card = encoder(codec);
        assumeTrue(card.equals(TestCards.nvidia(codec)), "other cards take other sizes");
        FFmpegCommand small = FFmpegCommand.of(
                Input.of(films.resolve("film.mkv")),
                Output.of(results.resolve("small.mp4")).videoEncoder(card).videoFilter(VideoFilter.of("scale=96:54")));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(small))
                .withMessageContaining("too small for the graphics card");
    }
}
