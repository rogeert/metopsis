package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Converts HDR films with four colours. Their values were worked out from the formulas of ITU-R BT.2100 and BT.2408,
 * not with FFmpeg: white and grey (60 %), red and the colour of skin, as an ordinary screen shows them.
 */
@Timeout(60)
class HdrIntegrationTest {

    private static final int[][] SHOWN = {{255, 255, 255}, {153, 153, 153}, {204, 26, 26}, {217, 166, 140}};

    /** White gets darker, to leave room for what is brighter. */
    private static final int TOLERANCE_OF_WHITE = 35;

    private static final int TOLERANCE = 10;

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path films;

    @TempDir
    private Path folder;

    @BeforeAll
    static void makeFilms() throws Exception {
        ffmpeg = InstalledFFmpeg.get();
        makeFilm("hdr10.mkv", "smpte2084", true, "573,512,512", "464,512,512", "358,451,599", "493,490,530");
        makeFilm("hlg.mkv", "arib-std-b67", true, "721,512,512", "531,512,512", "344,418,692", "584,460,552");
        makeFilm("untagged.mkv", "arib-std-b67", false, "721,512,512", "531,512,512", "344,418,692", "584,460,552");
        // The video itself says nothing about its colours, only the file around it.
        InstalledFFmpeg.generate(films, "-i", "hdr10.mkv", "-c", "copy", "-bsf:v",
                "hevc_metadata=colour_primaries=2:transfer_characteristics=2:matrix_coefficients=2", "-color_primaries",
                "bt2020", "-color_trc", "smpte2084", "-colorspace", "bt2020nc", "-color_range", "tv", "in-file.mkv");
    }

    /** One column for each colour, given as Y, Cb and Cr in 10 bits. */
    private static void makeFilm(String name, String transfer, boolean hasAllTags, String... colours) throws Exception {
        String[] planes = {"lum", "cb", "cr"};
        StringBuilder values = new StringBuilder();
        for (int plane = 0; plane < planes.length; plane++) {
            String expression = "0";
            for (int i = colours.length - 1; i >= 0; i--) {
                expression = "if(lt(X,(" + (i + 1) + "*W/4))," + colours[i].split(",")[plane] + "," + expression + ")";
            }
            values.append(plane == 0 ? "" : ":").append(planes[plane]).append("='").append(expression).append('\'');
        }
        String tags = hasAllTags ? ":colorprim=bt2020:colormatrix=bt2020nc" : "";
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i",
                "color=s=640x360:r=25:d=2,format=yuv420p10le,geq=" + values, "-c:v", "libx265", "-x265-params",
                "log-level=error:range=limited:master-display=G(13250,34500)B(7500,3000)R(34000,16000)WP(15635,16450)"
                        + "L(10000000,1):max-cll=1000,400:transfer=" + transfer + tags, name);
    }

    @ParameterizedTest
    @CsvSource({"hdr10.mkv, smpte2084, bt2020", "hlg.mkv, arib-std-b67, bt2020", "untagged.mkv, arib-std-b67, ",
        "in-file.mkv, smpte2084, bt2020"})
    void looksRightOnOrdinaryScreens(String name, String transfer, String primaries) throws Exception {
        MediaInfo film = ffmpeg.probe(films.resolve(name));
        assumeTrue(!name.equals("in-file.mkv") || HdrFormat.of(film.videoStreams().getFirst()).isPresent(),
                "This ffprobe doesn't tell colours that only the file names.");
        assertThat(film.videoStreams().getFirst().properties()).containsEntry("color_transfer", transfer);
        assertThat(film.videoStreams().getFirst().properties().get("color_primaries")).isEqualTo(primaries);

        HlsPackage hls = HlsPackage.of(film, folder.resolve("stream")).sizes(HlsSize.P360, HlsSize.P240);
        ffmpeg.run(hls);
        ffmpeg.run(Recipes.trim(film, Duration.ofMillis(500), Duration.ofSeconds(1), folder.resolve("part.mp4")));
        ffmpeg.run(Recipes.join(List.of(film, film), folder.resolve("all.mp4")));
        ffmpeg.run(Recipes.thumbnail(film, folder.resolve("p.png")));
        ffmpeg.run(Recipes.thumbnail(film, folder.resolve("p.jpg")));
        ffmpeg.run(Recipes.thumbnail(film, folder.resolve("p.webp")));

        assertThat(everythingAbout(films.resolve(name).toString())).contains("Mastering display", "Content light");
        for (String result : List.of("stream/video/360p/index.m3u8", "stream/video/240p/index.m3u8", "part.mp4",
                "all.mp4", "p.png", "p.jpg", "p.webp")) {
            assertColours(result);
        }
        for (String result : List.of("stream/video/360p/index.m3u8", "part.mp4", "all.mp4")) {
            assertThat(ffmpeg.probe(folder.resolve(result)).videoStreams().getFirst()).satisfies(video -> {
                assertThat(video.hasPixelFormat(PixelFormat.YUV420P)).isTrue();
                assertThat(video.properties()).containsEntry("color_transfer", "bt709")
                        .containsEntry("color_primaries", "bt709").containsEntry("color_space", "bt709");
            });
            assertThat(everythingAbout(result)).contains("color_transfer=bt709")
                    .doesNotContain("Mastering display", "Content light");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"p.png", "p.jpg", "p.webp"})
    void makesPicturesWithOddSizes(String picture) throws Exception {
        MediaInfo film = ffmpeg.probe(films.resolve("hdr10.mkv"));

        ffmpeg.run(Recipes.thumbnail(film, Duration.ofSeconds(1), 301, folder.resolve(picture)));

        assertColours(picture);
        assertThat(ffmpeg.probe(folder.resolve(picture)).videoStreams().getFirst().width()).isEqualTo(301);
    }

    /** Not HDR, but pictures of HD films also need other colours than the film has. */
    @ParameterizedTest
    @ValueSource(strings = {"p.png", "p.jpg", "p.webp"})
    void keepsTheColoursOfHdFilmsInPictures(String picture) throws Exception {
        InstalledFFmpeg.generate(folder, "-f", "lavfi", "-i", "color=white:s=640x360:r=25:d=1,format=gbrp,"
                + "drawbox=x=160:w=160:c=0x999999:t=fill,drawbox=x=320:w=160:c=0xCC1A1A:t=fill,"
                + "drawbox=x=480:w=160:c=0xD9A68C:t=fill,scale=out_color_matrix=bt709:out_range=tv,format=yuv420p",
                "-c:v", "libx264", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709",
                "hd.mp4");

        ffmpeg.run(Recipes.thumbnail(ffmpeg.probe(folder.resolve("hd.mp4")), folder.resolve(picture)));

        assertColours(picture);
    }

    /** Of the first picture. */
    private String everythingAbout(String film) throws Exception {
        Path answer = folder.resolve("frame.txt");
        Process process = new ProcessBuilder(
                        BinaryFinder.find(System::getenv).ffprobe().toString(), "-v", "error", "-select_streams", "v",
                        "-show_frames", "-read_intervals", "%+#1", film)
                .directory(folder.toFile()).redirectErrorStream(true).redirectOutput(answer.toFile()).start();
        assertThat(process.waitFor(Duration.ofSeconds(20))).isTrue();
        return Files.readString(answer);
    }

    /** Looks at one pixel in the middle of each column. */
    private void assertColours(String result) throws Exception {
        Path pixels = folder.resolve("pixels.rgb");
        InstalledFFmpeg.generate(folder, "-i", result, "-frames:v", "1", "-vf", "format=rgb24,scale=4:1:flags=neighbor",
                "-f", "rawvideo", pixels.toString());
        byte[] shown = Files.readAllBytes(pixels);
        for (int i = 0; i < SHOWN.length; i++) {
            for (int part = 0; part < 3; part++) {
                int tolerance = i == 0 ? TOLERANCE_OF_WHITE : TOLERANCE;
                assertThat(Byte.toUnsignedInt(shown[3 * i + part])).as("%s, colour %d, part %d", result, i, part)
                        .isBetween(SHOWN[i][part] - tolerance, SHOWN[i][part] + tolerance);
            }
        }
    }
}
