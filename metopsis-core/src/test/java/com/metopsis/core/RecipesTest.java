package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What the recipes tell FFmpeg, and what they refuse. */
class RecipesTest {

    private static final List<String> FIXED = List.of(
            "-hide_banner", "-nostats", "-loglevel", "level+warning", "-progress", "pipe:1", "-n",
            "-abort_on", "empty_output_stream");

    @TempDir
    private Path folder;

    /** What comes after the arguments that every recipe has. */
    private static String argumentsOf(FFmpegCommand command) {
        assertThat(command.arguments()).startsWith(FIXED.toArray(String[]::new));
        return String.join(" ", command.arguments().subList(FIXED.size(), command.arguments().size()));
    }

    private static AudioStream sound(int index, String codec, int channels, Disposition... dispositions) {
        return new AudioStream(index, Optional.of(codec), 48000, channels, Optional.empty(), OptionalLong.empty(),
                Set.of(dispositions), Map.of(), Map.of());
    }

    @ParameterizedTest
    @CsvSource({
        "aac,       2, a.m4a,  -c:a copy",
        "mp3,       2, a.m4a,  -c:a aac -b:a 192k",
        "mp3,       2, a.mp3,  -c:a copy",
        "aac,       2, a.MP3,  -c:a libmp3lame -b:a 192k",
        "aac,       1, a.mp3,  -c:a libmp3lame -b:a 192k",
        "ac3,       6, a.mp3,  -c:a libmp3lame -b:a 192k -ac 2",
        "opus,      2, a.opus, -c:a copy",
        "opus,      6, a.opus, -c:a copy",
        "ac3,       6, a.opus, -c:a libopus -b:a 128k -ac 2",
        "flac,      2, a.flac, -c:a copy",
        "ac3,       6, a.flac, -c:a flac",
        "pcm_s16le, 2, a.wav,  -c:a copy",
        "pcm_s24le, 6, a.wav,  -c:a pcm_s16le"
    })
    void copiesTheSoundIfItFitsAndEncodesItOtherwise(String codec, int channels, String target, String expected) {
        MediaInfo film = Films.info(Films.video(0, 1920, 1080), sound(1, codec, channels));

        assertThat(argumentsOf(Recipes.audioOnly(film, Path.of(target))))
                .isEqualTo("-i file:film.mkv -map 0:1 " + expected + " file:" + target);
    }

    @Test
    void takesTheTrackThatPlayersChoose() {
        MediaInfo marked = Films.info(sound(1, "aac", 2), sound(2, "aac", 2, Disposition.DEFAULT));
        MediaInfo unmarked = Films.info(sound(1, "aac", 2), sound(2, "aac", 2));

        assertThat(argumentsOf(Recipes.audioOnly(marked, Path.of("a.m4a")))).contains("-map 0:2 ");
        assertThat(argumentsOf(Recipes.audioOnly(unmarked, Path.of("a.m4a")))).contains("-map 0:1 ");
    }

    @Test
    void refusesAFilmWithoutSound() {
        MediaInfo silent = Films.info(Films.video(0, 1920, 1080));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.audioOnly(silent, Path.of("a.mp3")))
                .withMessage("There is no sound in film.mkv.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a.mp4", "a", ".mp3", "a.mp3.txt"})
    void refusesAnEndingThatIsNoSoundFile(String target) {
        MediaInfo film = Films.info(sound(0, "aac", 2));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.audioOnly(film, Path.of(target)))
                .withMessage("The name of a sound file must end in .m4a, .mp3, .opus, .flac or .wav, but this one is \""
                        + target + "\".");
    }

    @Test
    void refusesTheInputAsTheTarget() throws IOException {
        Path song = Files.createFile(folder.resolve("song.mp3"));
        Path otherName = folder.resolve("other.mp3");
        Files.createLink(otherName, song);
        MediaInfo info = Films.of(Input.of(song), sound(0, "mp3", 2));

        for (Path target : List.of(song, folder.resolve("x/../song.mp3"), otherName)) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> Recipes.audioOnly(info, target))
                    .withMessageStartingWith("The target is the input itself: " + target);
        }
        assertThat(Recipes.audioOnly(info, folder.resolve("new.mp3")).existingOutputs()).isEmpty();
    }

    @Test
    void namesTheAddressIfThereIsNoFile() {
        MediaInfo stream = Films.of(Input.of("https://example.com/live"), Films.video(0, 1920, 1080));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.audioOnly(stream, Path.of("a.mp3")))
                .withMessage("There is no sound in https://example.com/live.");
    }

    private static MediaInfo filmOf(Duration length, VideoStream video) {
        MediaInfo info = Films.info(video, sound(1, "aac", 2));
        return new MediaInfo(info.input(), info.formatName(), Optional.ofNullable(length), info.sizeBytes(),
                info.bitRate(), info.streams(), info.chapters(), info.tags(), info.properties(), info.rawJson());
    }

    private static MediaInfo lasting(Duration length) {
        return filmOf(length, Films.video(0, 1920, 1080));
    }

    @ParameterizedTest
    @CsvSource({
        "p.jpg,  -c:v mjpeg -q:v 2",
        "p.JPEG, -c:v mjpeg -q:v 2",
        "p.png,  -c:v png -pix_fmt rgb24",
        "p.webp, -c:v libwebp"
    })
    void makesAPictureFromATenthOfTheFilm(String target, String encoding) {
        assertThat(argumentsOf(Recipes.thumbnail(lasting(Duration.ofSeconds(20)), Path.of(target))))
                .isEqualTo("-ss 2 -threads 1 -i file:film.mkv -map 0:0 " + encoding
                        + " -frames:v 1 -update 1 -threads 1 file:" + target);
    }

    @Test
    void takesTheFirstPictureIfTheLengthIsUnknownOrShort() {
        assertThat(argumentsOf(Recipes.thumbnail(lasting(null), Path.of("p.jpg")))).startsWith("-threads 1 -i ");
        assertThat(argumentsOf(Recipes.thumbnail(lasting(Duration.ofMillis(999)), Path.of("p.jpg"))))
                .startsWith("-threads 1 -i ");
        assertThat(argumentsOf(Recipes.thumbnail(lasting(Duration.ofSeconds(1)), Path.of("p.jpg"))))
                .startsWith("-ss 0.1 ");
    }

    @Test
    void makesAPictureAtACertainTime() {
        MediaInfo film = lasting(Duration.ofSeconds(20));

        assertThat(argumentsOf(Recipes.thumbnail(film, Duration.ofMillis(19_999), Path.of("p.jpg"))))
                .startsWith("-ss 19.999 ");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnail(film, Duration.ofSeconds(20), Path.of("p.jpg")))
                .withMessage("The picture of film.mkv ends at 0:20, so there is none at 0:20.");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnail(film, Duration.ofMillis(3_723_500), Path.of("p.jpg")))
                .withMessage("The picture of film.mkv ends at 0:20, so there is none at 1:02:03.5.");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnail(film, Duration.ofSeconds(-1), Path.of("p.jpg")))
                .withMessageContaining("must not be negative");
    }

    @Test
    void takesPicturesFromTheMiddleOfEqualParts() {
        assertThat(argumentsOf(Recipes.thumbnails(lasting(Duration.ofSeconds(20)), 2, 640, Path.of("p.jpg"))))
                .isEqualTo("-ss 5 -threads 1 -i file:film.mkv -ss 15 -threads 1 -i file:film.mkv"
                        + " -map 0:0 -c:v mjpeg -vf scale=640:360,setsar=1 -q:v 2 -frames:v 1 -update 1 -threads 1"
                        + " file:p-1.jpg"
                        + " -map 1:0 -c:v mjpeg -vf scale=640:360,setsar=1 -q:v 2 -frames:v 1 -update 1 -threads 1"
                        + " file:p-2.jpg");
    }

    @Test
    void numbersPicturesSoThatTheySort() {
        assertThat(Recipes.thumbnailFiles(9, Path.of("a", "p.x.jpg")))
                .hasSize(9)
                .startsWith(Path.of("a", "p.x-1.jpg"))
                .endsWith(Path.of("a", "p.x-9.jpg"));
        assertThat(Recipes.thumbnailFiles(10, Path.of("p.jpg")))
                .startsWith(Path.of("p-01.jpg"))
                .endsWith(Path.of("p-10.jpg"));
        assertThat(Recipes.thumbnailFiles(1, Path.of("p.jpg"))).containsExactly(Path.of("p-1.jpg"));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 21, 640})
    void refusesAStrangeNumberOfPictures(int count) {
        MediaInfo film = lasting(Duration.ofHours(1));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnails(film, count, Path.of("p.jpg")))
                .withMessage("The number of pictures goes from 1 to 20, but is " + count + ".");
        assertThatIllegalArgumentException().isThrownBy(() -> Recipes.thumbnailFiles(count, Path.of("p.jpg")));
    }

    @Test
    void refusesSeveralPicturesThatWouldBeTheSame() {
        MediaInfo tenFrames = lasting(Duration.ofMillis(400));

        assertThat(Recipes.thumbnails(tenFrames, 5, Path.of("p.jpg"))).isNotNull();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnails(tenFrames, 6, Path.of("p.jpg")))
                .withMessage("film.mkv is too short for 6 pictures. Ask for at most 5.");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnails(lasting(null), 2, Path.of("p.jpg")))
                .withMessageStartingWith("The length of film.mkv is unknown");
    }

    @ParameterizedTest
    @CsvSource({
        // width, height, rotation, shape of a pixel, largest width, filter
        "1920, 1080, NONE,         1:1,   1920, ''",
        "1920, 1080, NONE,         1:1,   4000, ''",
        "1920, 1080, NONE,         1:1,   640,  640:360",
        "1920, 1080, CLOCKWISE_90, 1:1,   540,  540:960",
        "1920, 1080, CLOCKWISE_90, 1:1,   1080, ''",
        "720,  576,  NONE,         64:45, 4000, 1024:576",
        "4000, 20,   NONE,         1:1,   16,   16:1"
    })
    void neverMakesAPictureLargerThanTheFilm(
            int width, int height, Rotation rotation, String pixelShape, int maxWidth, String size) {
        MediaInfo film = filmOf(Duration.ofSeconds(20),
                Films.video(0, width, height, rotation, Map.of("sample_aspect_ratio", pixelShape)));

        String arguments = argumentsOf(Recipes.thumbnail(film, Duration.ZERO, maxWidth, Path.of("p.jpg")));

        if (size.isEmpty()) {
            assertThat(arguments).doesNotContain("scale=");
        } else {
            assertThat(arguments).contains("-vf scale=" + size + ",setsar=1 ");
        }
    }

    @Test
    void refusesAWidthThatIsTooSmall() {
        MediaInfo film = lasting(Duration.ofSeconds(20));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnails(film, 15, 12, Path.of("p.jpg")))
                .withMessage("The width must be at least 16, but is 12.");
    }

    @Test
    void refusesPicturesWithoutAFilm() {
        MediaInfo song = Films.of(Input.of(Path.of("song.mp3")), sound(0, "mp3", 2), Films.coverArt(1));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnail(song, Path.of("p.jpg")))
                .withMessage("There is no film in song.mp3, only sound.");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.thumbnail(lasting(Duration.ofSeconds(9)), Path.of("p.gif")))
                .withMessage("The name of a picture must end in .jpg, .jpeg, .png or .webp, but this one is \"p.gif\".");
    }

    @Test
    void looksForTheTimeInMpegTsFromTenSecondsBefore() {
        MediaInfo film = lasting(Duration.ofSeconds(60));
        MediaInfo broadcast = new MediaInfo(film.input(), "mpegts", film.duration(), film.sizeBytes(), film.bitRate(),
                film.streams(), film.chapters(), film.tags(), film.properties(), film.rawJson());

        assertThat(argumentsOf(Recipes.thumbnail(broadcast, Duration.ofMillis(17_100), Path.of("p.webp"))))
                .isEqualTo("-ss 7.1 -threads 1 -i file:film.mkv -map 0:0 -c:v libwebp -ss 10 -frames:v 1 -update 1"
                        + " -threads 1 file:p.webp");
        assertThat(argumentsOf(Recipes.thumbnail(broadcast, Duration.ofSeconds(4), Path.of("p.webp"))))
                .isEqualTo("-threads 1 -i file:film.mkv -map 0:0 -c:v libwebp -ss 4 -frames:v 1 -update 1 -threads 1"
                        + " file:p.webp");
    }

    @Test
    void warnsThatHdrLooksPale() {
        MediaInfo film = filmOf(Duration.ofSeconds(20),
                Films.video(0, 1920, 1080, Rotation.NONE, Map.of("color_transfer", "smpte2084")));

        assertThat(CapturedLog.of(() -> Recipes.thumbnail(film, Path.of("p.jpg")))).contains("HDR10", "pale", "p.jpg");
    }

    @Test
    void findsAllPicturesThatExist() throws IOException {
        Files.createFile(folder.resolve("100% p-2.jpg"));

        assertThat(Recipes.thumbnails(lasting(Duration.ofSeconds(20)), 3, folder.resolve("100% p.jpg")).existingOutputs())
                .containsExactly(folder.resolve("100% p-2.jpg"));
    }
}
