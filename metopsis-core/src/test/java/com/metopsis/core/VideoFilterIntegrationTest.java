package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** With a film of three seconds that is red, green, blue and white in its quarters, from the upper left on. */
@Timeout(60)
class VideoFilterIntegrationTest {

    private static final int TOLERANCE = 12;
    private static final Duration SECOND = Duration.ofSeconds(1);

    /** Each character is special to FFmpeg. Windows allows fewer of them. */
    private static final String DIFFICULT =
            File.separatorChar == '/' ? "it's [a], b;c: d\\e = 100%" : "it's [a], b;c = 100%";

    /** FFmpeg leaves out spaces at the end, and Windows too. */
    private static final String AT_THE_END = File.separatorChar == '/' ? " " : "";

    @TempDir
    private static Path films;

    private static FFmpeg ffmpeg;

    @TempDir
    private Path folder;

    @BeforeAll
    static void makeFilm() throws Exception {
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "color=red:s=320x180:r=10:d=3,"
                        + "drawbox=x=160:w=160:h=90:color=0x00ff00:t=fill,drawbox=y=90:w=160:h=90:color=blue:t=fill,"
                        + "drawbox=x=160:y=90:w=160:h=90:color=white:t=fill,format=rgb24",
                "-c:v", "ffv1", "film.mkv");
        InstalledFFmpeg.generate(films, "-f", "lavfi", "-i", "color=yellow:s=40x20:d=1", "-frames:v", "1",
                "logo.png");
    }

    @Test
    void movesThePicture() throws Exception {
        assertCorners(VideoFilter.mirror(), Color.GREEN, Color.RED, Color.WHITE, Color.BLUE);
        assertCorners(VideoFilter.turn(Rotation.CLOCKWISE_90), Color.BLUE, Color.RED, Color.WHITE, Color.GREEN);
        assertCorners(VideoFilter.turn(Rotation.CLOCKWISE_180), Color.WHITE, Color.BLUE, Color.GREEN, Color.RED);
        assertCorners(VideoFilter.turn(Rotation.CLOCKWISE_270), Color.GREEN, Color.WHITE, Color.RED, Color.BLUE);
        assertCorners(VideoFilter.crop(100, 60, 0, 20), Color.RED, Color.RED, Color.RED, Color.RED);
        assertCorners(VideoFilter.crop(100, 60), Color.RED, Color.GREEN, Color.BLUE, Color.WHITE);
    }

    @Test
    void changesTheSize() throws Exception {
        BufferedImage stretched = pictureAt(Duration.ZERO, VideoFilter.stretch(200, 200));
        BufferedImage boxed = pictureAt(Duration.ZERO, VideoFilter.letterbox(200, 200));

        assertThat(List.of(stretched.getWidth(), stretched.getHeight())).containsExactly(200, 200);
        assertColour(stretched, 10, 10, Color.RED);
        assertThat(List.of(boxed.getWidth(), boxed.getHeight())).containsExactly(200, 200);
        assertColour(boxed, 100, 35, Color.BLACK);
        assertColour(boxed, 10, 52, Color.RED);
        assertColour(boxed, 190, 148, Color.WHITE);
        assertColour(boxed, 100, 165, Color.BLACK);
    }

    /** Stored as 320 x 180, but shown twice as wide: in a square, only a quarter of the height remains. */
    @Test
    void keepsTheShapeOfPixelsThatAreNotSquare() throws Exception {
        BufferedImage boxed =
                pictureAt(Duration.ZERO, VideoFilter.of("setsar=2"), VideoFilter.letterbox(320, 320));

        assertColour(boxed, 10, 110, Color.BLACK);
        assertColour(boxed, 10, 122, Color.RED);
    }

    @Test
    void fades() throws Exception {
        VideoFilter[] fades = {VideoFilter.fadeIn(SECOND), VideoFilter.fadeOut(Duration.ofSeconds(2), SECOND)};

        assertColour(pictureAt(Duration.ZERO, fades), 10, 10, Color.BLACK);
        assertColour(pictureAt(Duration.ofMillis(1500), fades), 10, 10, Color.RED);
        assertThat(pictureAt(Duration.ofMillis(2900), fades).getRGB(10, 10) >> 16 & 0xff).isLessThan(60);
    }

    @Test
    void putsLogosIntoTheCorners() throws Exception {
        Path logo = Files.copy(films.resolve("logo.png"), folder.resolve(DIFFICULT + ".png" + AT_THE_END));

        BufferedImage picture = pictureAt(
                SECOND, VideoFilter.logo(logo, Corner.TOP_LEFT, 10), VideoFilter.logo(logo, Corner.TOP_RIGHT, 0),
                VideoFilter.logo(logo, Corner.BOTTOM_LEFT, 0), VideoFilter.logo(logo, Corner.BOTTOM_RIGHT, 10));

        assertColour(picture, 5, 5, Color.RED);
        assertColour(picture, 30, 20, Color.YELLOW);
        assertColour(picture, 300, 10, Color.YELLOW);
        assertColour(picture, 20, 170, Color.YELLOW);
        assertColour(picture, 290, 160, Color.YELLOW);
        assertColour(picture, 315, 175, Color.WHITE);
    }

    /** The right subtitle has text in the first second only, the other one never in this film. */
    @Test
    void burnsSubtitlesIn() throws Exception {
        Path early = Files.writeString(
                folder.resolve(DIFFICULT + ".srt" + AT_THE_END), "1\n00:00:00,000 --> 00:00:01,000\nMMMMMMMM\n");
        Files.writeString(folder.resolve("late.srt"), "1\n00:01:00,000 --> 00:01:01,000\nMMMMMMMM\n");
        Path film = folder.resolve(DIFFICULT + ".mkv");
        InstalledFFmpeg.generate(folder, "-i", films.resolve("film.mkv").toString(), "-i", "late.srt", "-i",
                "file:" + early, "-map", "0", "-map", "1", "-map", "2", "-c:v", "copy", "file:" + film);

        for (VideoFilter filter : List.of(VideoFilter.burnIn(early), VideoFilter.burnIn(film, 1))) {
            assertThat(isUntouched(pictureAt(Duration.ofMillis(500), filter))).isFalse();
            assertThat(isUntouched(pictureAt(Duration.ofMillis(1500), filter))).isTrue();
        }
        assertThat(isUntouched(pictureAt(Duration.ofMillis(500), VideoFilter.burnIn(film, 0)))).isTrue();
    }

    @ParameterizedTest
    @EnumSource
    void takesEveryStrength(FilterStrength strength) throws Exception {
        assertCorners(VideoFilter.denoise(strength), Color.RED, Color.GREEN, Color.BLUE, Color.WHITE);
        assertCorners(VideoFilter.sharpen(strength), Color.RED, Color.GREEN, Color.BLUE, Color.WHITE);
    }

    static Stream<VideoFilter> thoseThatChangeNothing() {
        return Stream.of(VideoFilter.turn(Rotation.NONE), VideoFilter.deinterlace(), VideoFilter.brightness(0),
                VideoFilter.contrast(1), VideoFilter.saturation(1), VideoFilter.maxSize(1280, 720));
    }

    @ParameterizedTest
    @MethodSource("thoseThatChangeNothing")
    void leavesThePictureAsItIs(VideoFilter filter) throws Exception {
        assertCorners(filter, Color.RED, Color.GREEN, Color.BLUE, Color.WHITE);
    }

    @Test
    void changesTheBrightness() throws Exception {
        BufferedImage darker = pictureAt(Duration.ZERO, VideoFilter.brightness(-0.5));

        assertThat(new Color(darker.getRGB(310, 170)).getRed()).isCloseTo(106, within(TOLERANCE));
    }

    @Test
    void takesTheColoursAway() throws Exception {
        Color red = new Color(pictureAt(Duration.ZERO, VideoFilter.saturation(0)).getRGB(10, 10));

        assertThat(red.getRed()).isCloseTo(red.getGreen(), within(3)).isCloseTo(red.getBlue(), within(3));
    }

    private void assertCorners(VideoFilter filter, Color... colours) throws Exception {
        BufferedImage picture = pictureAt(Duration.ZERO, filter);
        int right = picture.getWidth() - 5;
        int bottom = picture.getHeight() - 5;
        assertColour(picture, 5, 5, colours[0]);
        assertColour(picture, right, 5, colours[1]);
        assertColour(picture, 5, bottom, colours[2]);
        assertColour(picture, right, bottom, colours[3]);
    }

    private static boolean isUntouched(BufferedImage picture) {
        int blue = new Color(picture.getRGB(5, 95)).getBlue();
        for (int x = 0; x < 160; x++) {
            for (int y = 95; y < 180; y++) {
                Color colour = new Color(picture.getRGB(x, y));
                if (Math.abs(colour.getBlue() - blue) > TOLERANCE || colour.getRed() > TOLERANCE && x < 155) {
                    return false;
                }
            }
        }
        return true;
    }

    private static void assertColour(BufferedImage picture, int x, int y, Color expected) {
        Color colour = new Color(picture.getRGB(x, y));
        assertThat(new int[] {colour.getRed(), colour.getGreen(), colour.getBlue()}).as(x + ", " + y).satisfies(is -> {
            assertThat(is[0]).isCloseTo(expected.getRed(), within(TOLERANCE));
            assertThat(is[1]).isCloseTo(expected.getGreen(), within(TOLERANCE));
            assertThat(is[2]).isCloseTo(expected.getBlue(), within(TOLERANCE));
        });
    }

    /** A picture of the film after the filters. */
    private BufferedImage pictureAt(Duration time, VideoFilter... filters) throws Exception {
        Path changed = folder.resolve("changed.mkv");
        Output output = Output.of(changed).videoEncoder("ffv1");
        for (VideoFilter filter : filters) {
            output = output.videoFilter(filter);
        }
        ffmpeg.run(FFmpegCommand.of(Input.of(films.resolve("film.mkv")), output).overwrite());
        InstalledFFmpeg.generate(folder, "-ss", time.toMillis() + "ms", "-i", "changed.mkv", "-frames:v", "1",
                "-pix_fmt", "rgb24", "picture.png");
        return ImageIO.read(folder.resolve("picture.png").toFile());
    }
}
