package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.within;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Makes packages in other codecs than H.264, and without encoding the picture. */
@Timeout(180)
class HlsCodecIntegrationTest {

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path results;

    @BeforeAll
    static void makeFilms() throws Exception {
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=7", "-f", "lavfi", "-i",
                "sine=d=7", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-g", "50", "-c:a", "aac",
                "h264.mp4");
        InstalledFFmpeg.generate(films, "-i", "h264.mp4", "-c:v", "libx265", "-preset", "ultrafast", "-c:a", "copy",
                "hevc.mkv");
        InstalledFFmpeg.generate(films, "-i", "h264.mp4", "-c", "copy", "h264.ts");
    }

    private HlsPackage packageOf(String film) throws InterruptedException {
        return HlsPackage.of(ffmpeg.probe(films.resolve(film)), results.resolve("stream")).sizes(HlsSize.P240)
                .segmentLength(Duration.ofSeconds(2)).preset(Preset.ULTRAFAST);
    }

    private List<Double> lengths(HlsPackage hls) throws IOException {
        Path playlist = hls.masterPlaylist().resolveSibling("video/240p/index.m3u8");
        return Pattern.compile("#EXTINF:([0-9.]+)").matcher(Files.readString(playlist)).results()
                .map(found -> Double.valueOf(found.group(1))).toList();
    }

    @ParameterizedTest
    @CsvSource({"H265, hvc1\\.1\\., 7", "AV1, av01\\.0\\.0\\dM\\.08, 4"})
    void encodesInOtherCodecs(VideoCodec codec, String name, int seconds) throws Exception {
        MediaInfo film = ffmpeg.probe(films.resolve("h264.mp4"));
        HlsPackage hls = HlsPackage.of(
                        film.input().duration(Duration.ofSeconds(seconds)), film, results.resolve("stream"))
                .sizes(HlsSize.P240).segmentLength(Duration.ofSeconds(2)).preset(Preset.ULTRAFAST).videoCodec(codec);

        assertThat(ffmpeg.run(hls).ending()).isEqualTo(Ending.COMPLETED);

        assertThat(Files.readString(hls.masterPlaylist())).containsPattern("CODECS=\"" + name)
                .contains(",mp4a.40.2\"", "#EXT-X-INDEPENDENT-SEGMENTS");
        assertThat(lengths(hls)).startsWith(2.0, 2.0);
        assertThat(ffmpeg.probe(hls.masterPlaylist()).videoStreams().getFirst().hasCodec(codec)).isTrue();
    }

    /** A new scene shortly before the end of a segment must not make the encoder skip that key frame. */
    @Test
    void cutsWhereAskedAlsoAfterANewScene() throws Exception {
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=3.8", "-f", "lavfi", "-i",
                "mandelbrot=s=320x180:r=25", "-filter_complex", "[0][1]concat", "-t", "8", "-c:v", "libx264",
                "-preset", "ultrafast", "-pix_fmt", "yuv420p", "scenes.mp4");
        HlsPackage hls = packageOf("scenes.mp4").preset(Preset.MEDIUM).videoCodec(VideoCodec.H265);

        ffmpeg.run(hls);

        assertThat(lengths(hls)).containsExactly(2.0, 2.0, 2.0, 2.0);
    }

    @ParameterizedTest
    @CsvSource({"h264.mp4, FMP4, avc1\\.", "h264.mp4, MPEG_TS, avc1\\.", "h264.ts, FMP4, avc1\\.",
        "hevc.mkv, FMP4, hvc1\\."})
    void copiesThePicture(String film, HlsSegmentFormat format, String name) throws Exception {
        HlsPackage hls = packageOf(film).segmentFormat(format).copyVideo();

        assertThat(ffmpeg.run(hls).ending()).isEqualTo(Ending.COMPLETED);

        assertThat(Files.readString(hls.masterPlaylist())).containsPattern("CODECS=\"" + name)
                .contains("RESOLUTION=320x180").doesNotContain("INDEPENDENT");
        assertThat(lengths(hls).stream().mapToDouble(Double::doubleValue).sum()).isCloseTo(7, within(0.1));
        assertThat(pictures(hls.masterPlaylist())).as("every picture").isEqualTo(175);
        assertThat(ffmpeg.probe(hls.masterPlaylist()).videoStreams().getFirst().hasCodec(
                name.startsWith("avc1") ? VideoCodec.H264 : VideoCodec.H265)).isTrue();
    }

    private static long pictures(Path film) throws InterruptedException {
        return ffmpeg.run(FFmpegCommand.raw("-i", film.toString(), "-map", "0:v", "-f", "null", "-"))
                .lastProgress().orElseThrow().frame().orElseThrow();
    }

    @Test
    void warnsAboutKeyFramesThatAreFarApart() throws Exception {
        HlsPackage hls = packageOf("hevc.mkv").segmentLength(Duration.ofSeconds(1)).copyVideo();

        String log = CapturedLog.of(() -> assertThatCode(() -> ffmpeg.run(hls)).doesNotThrowAnyException());

        assertThat(lengths(hls)).hasSize(1);
        assertThat(log).contains("a segment of 7 seconds", "copyVideo()");
    }
}
