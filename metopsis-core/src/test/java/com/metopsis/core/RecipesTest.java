package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What the recipes tell FFmpeg, and what they refuse. */
class RecipesTest {

    private static final String TONES = "tonemap=mobius:param=0.5:desat=0:peak=4.926108374384237,"
            + "sidedata=delete:MASTERING_DISPLAY_METADATA,sidedata=delete:CONTENT_LIGHT_LEVEL";

    private static final List<String> FIXED = List.of(
            "-hide_banner", "-nostats", "-loglevel", "level+info", "-progress", "pipe:1", "-n",
            "-abort_on", "empty_output_stream");

    @TempDir
    private Path folder;

    private static final Duration FIVE = Duration.ofSeconds(5);
    private static final Duration SEVEN = Duration.ofSeconds(7);

    /** What comes after the arguments that every recipe has. */
    private static String argumentsOf(FFmpegCommand command) {
        assertThat(command.arguments()).startsWith(FIXED.toArray(String[]::new));
        return withoutFixed(command);
    }

    private static String withoutFixed(FFmpegCommand command) {
        return String.join(" ", command.arguments().subList(FIXED.size(), command.arguments().size()));
    }

    private static MediaInfo in(String formatName, MediaInfo film) {
        return new MediaInfo(film.input(), formatName, film.duration(), film.sizeBytes(), film.bitRate(),
                film.streams(), film.chapters(), film.tags(), film.properties(), film.rawJson());
    }

    private static MediaInfo song(String name, String codec) {
        return Films.of(Input.of(Path.of(name)), sound(0, codec, 2), Films.coverArt(1));
    }

    private static AudioStream sound(int index, String codec, int channels, Disposition... dispositions) {
        return new AudioStream(index, Optional.of(codec), 48000, channels, Optional.empty(), OptionalLong.empty(),
                Set.of(dispositions), Map.of(), Map.of());
    }

    @ParameterizedTest
    @CsvSource({
        "aac,       2, a.m4a,  -c:a copy",
        "mp3,       2, a.m4a,  -c:a aac -b:a 192k",
        "mp3,       1, a.m4a,  -c:a aac -b:a 96k",
        "ac3,       6, a.m4a,  -c:a aac -b:a 192k -ac 2",
        "mp3,       2, a.mp3,  -c:a copy",
        "aac,       2, a.MP3,  -c:a libmp3lame -b:a 192k",
        "aac,       1, a.mp3,  -c:a libmp3lame -b:a 192k",
        "ac3,       6, a.mp3,  -c:a libmp3lame -b:a 192k -ac 2",
        "opus,      2, a.opus, -c:a copy",
        "opus,      6, a.opus, -c:a copy",
        "ac3,       6, a.opus, -c:a libopus -b:a 128k -ac 2",
        "flac,      2, a.flac, -c:a flac",
        "ac3,       6, a.flac, -c:a flac",
        "pcm_s16le, 2, a.wav,  -c:a copy -rf64 auto",
        "pcm_s24le, 6, a.wav,  -c:a pcm_s16le -rf64 auto"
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
        "p.jpg,  -c:v mjpeg FILTER -q:v 2",
        "p.JPEG, -c:v mjpeg FILTER -q:v 2",
        "p.png,  -c:v png FILTER -pix_fmt rgb24",
        "p.webp, -c:v libwebp FILTER"
    })
    void makesAPictureFromATenthOfTheFilm(String target, String encoding) {
        assertThat(argumentsOf(Recipes.thumbnail(lasting(Duration.ofSeconds(20)), Path.of(target))))
                .isEqualTo("-ss 2 -threads 1 -noaccurate_seek -i file:film.mkv -map 0:0 "
                        + encoding.replace("FILTER", "-vf fps=25:start_time=0") + " -frames:v 1 -update 1 -threads 1"
                        + " file:" + target);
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
                .isEqualTo("-ss 5 -threads 1 -noaccurate_seek -i file:film.mkv"
                        + " -ss 15 -threads 1 -noaccurate_seek -i file:film.mkv"
                        + " -map 0:0 -c:v mjpeg -vf fps=25:start_time=0,scale=640:360,setsar=1 -q:v 2 -frames:v 1"
                        + " -update 1 -threads 1 file:p-1.jpg -map 1:0 -c:v mjpeg -vf"
                        + " fps=25:start_time=0,scale=640:360,setsar=1 -q:v 2 -frames:v 1 -update 1 -threads 1"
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
            assertThat(arguments).contains("-vf fps=25:start_time=0,scale=" + size + ",setsar=1 ");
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
                .withMessage("The name of a picture must end in .jpg, .jpeg, .png or .webp, but this one is"
                + " \"p.gif\".");
    }

    @Test
    void looksForTheTimeInMpegTsFromTenSecondsBefore() {
        MediaInfo broadcast = in("mpegts", lasting(Duration.ofSeconds(60)));

        assertThat(argumentsOf(Recipes.thumbnail(broadcast, Duration.ofMillis(17_200), Path.of("p.webp"))))
                .isEqualTo("-ss 7.2 -threads 1 -noaccurate_seek -i file:film.mkv -map 0:0 -c:v libwebp -ss 10 -vf"
                + " fps=25:start_time=0 -frames:v 1 -update 1"
                        + " -threads 1 file:p.webp");
        assertThat(argumentsOf(Recipes.thumbnail(broadcast, Duration.ofSeconds(4), Path.of("p.webp"))))
                .isEqualTo("-threads 1 -i file:film.mkv -map 0:0 -c:v libwebp -ss 4 -vf fps=25:start_time=0 -frames:v"
                + " 1 -update 1 -threads 1"
                        + " file:p.webp");
    }

    @Test
    void convertsHdrAfterResizing() {
        MediaInfo film = filmOf(Duration.ofSeconds(20), Films.video(
                0, 1920, 1080, Rotation.NONE, Map.of("color_transfer", "smpte2084", "color_primaries", "smpte432")));

        assertThat(argumentsOf(Recipes.thumbnail(film, Duration.ofSeconds(2), 640, Path.of("p.jpg")))).contains(
                ",scale=640:360,setsar=1,format=yuv444p10le,zscale=t=linear:p=bt709:npl=203:tin=smpte2084:pin=smpte432:"
                        + "min=bt2020nc,format=gbrpf32le," + TONES
                        + ",zscale=t=bt709:r=pc:d=ordered,format=gbrp,scale=out_color_matrix=bt601:"
                        + "flags=accurate_rnd+full_chroma_int:out_range=pc,format=yuvj420p ");
    }

    /** In full range, with all tags that a film can have. */
    @Test
    void convertsHdrInPartsAndJoinedFilms() {
        MediaInfo film = Films.info(Films.video(0, 1920, 1080, Rotation.NONE, Map.of("color_transfer", "arib-std-b67",
                "color_primaries", "bt2020", "color_space", "bt2020nc", "color_range", "pc")));
        String toSdr = "zscale=t=linear:p=bt709:npl=203:agamma=0:tin=arib-std-b67:pin=bt2020:min=bt2020nc:rin=pc,"
                + "format=gbrpf32le," + TONES + ",zscale=t=bt709:m=bt709:r=tv:d=ordered,format=yuv420p";

        assertThat(argumentsOf(Recipes.trim(film, FIVE, SEVEN, Path.of("part.mp4"))))
                .contains(" -vf fps=25:start_time=0," + toSdr + " ");
        assertThat(argumentsOf(Recipes.join(List.of(film, film), Path.of("all.mp4"))))
                .contains("[0:0]scale=1920:1080,setsar=1," + toSdr + ",pad=1920:1080:-1:-1,fps=");
    }

    /** Dolby Vision without a picture for other screens. */
    @Test
    void warnsAboutColoursThatCannotBeConverted() {
        MediaInfo film = filmOf(Duration.ofSeconds(20), Films.video(
                0, 1920, 1080, Rotation.NONE, Map.of("color_transfer", "smpte2084", "color_space", "ipt-c2")));

        assertThat(argumentsOf(Recipes.thumbnail(film, Path.of("p.jpg")))).doesNotContain("zscale");
        assertThat(CapturedLog.of(() -> Recipes.thumbnail(film, Path.of("p.jpg"))))
                .contains("HDR10", "look wrong", "ipt-c2", "p.jpg");
    }

    @Test
    void findsAllPicturesThatExist() throws IOException {
        Files.createFile(folder.resolve("100% p-2.jpg"));

        assertThat(Recipes.thumbnails(lasting(Duration.ofSeconds(20)), 3, folder.resolve("100% p.jpg"))
                .existingOutputs())
                .containsExactly(folder.resolve("100% p-2.jpg"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"part.mp4", "part.m4v", "part.mov", "part.mkv"})
    void cutsExactlyByEncoding(String target) {
        assertThat(argumentsOf(Recipes.trim(lasting(Duration.ofSeconds(20)), FIVE, SEVEN, Path.of(target))))
                .isEqualTo("-ss 5 -noaccurate_seek -i file:film.mkv -map 0:0 -map 0:1 -c:v libx264 -crf 18"
                        + " -pix_fmt yuv420p"
                        + " -c:a aac" + (target.endsWith(".m4v") ? " -f mp4" : "") + " -t 2 -vf fps=25:start_time=0"
                        + " -b:a:0 192k"
                        + " -af aresample=async=1:first_pts=0,apad=whole_dur=0.1,asetpts=N/SR/TB -map_chapters -1"
                        + " file:" + target);
    }

    @Test
    void cutsMpegTsInTwoSteps() {
        MediaInfo broadcast = in("mpegts", lasting(Duration.ofSeconds(60)));

        assertThat(argumentsOf(Recipes.trim(
                        broadcast, Duration.ofSeconds(17), Duration.ofSeconds(19), Path.of("part.mp4"))))
                .startsWith("-ss 7 -noaccurate_seek -i file:film.mkv ").contains(" -ss 10 ", "whole_dur=10.1,");
        assertThat(argumentsOf(Recipes.trim(broadcast, Duration.ofSeconds(4), FIVE, Path.of("part.mp4"))))
                .startsWith("-i file:film.mkv ").contains(" -ss 4 ", "whole_dur=4.1,");
    }

    @Test
    void keepsAllAudioTracksOfAPart() {
        MediaInfo surround = Films.info(
                Films.video(0, 1920, 1080), sound(1, "aac", 2), sound(2, "ac3", 6), sound(4, "aac", 1),
                Films.subtitles(3, "subrip"));
        MediaInfo silent = Films.info(Films.coverArt(0), Films.video(1, 1920, 1080));

        assertThat(argumentsOf(Recipes.trim(surround, FIVE, SEVEN, Path.of("part.mp4"))))
                .contains("-map 0:0 -map 0:1 -map 0:2 -map 0:4 -c:v", " -b:a:0 192k -b:a:1 384k -b:a:2 96k ");
        assertThat(argumentsOf(Recipes.trim(silent, FIVE, SEVEN, Path.of("part.mp4"))))
                .isEqualTo("-ss 5 -noaccurate_seek -i file:film.mkv -map 0:1 -c:v libx264 -crf 18 -pix_fmt yuv420p"
                        + " -t 2 -vf fps=25:start_time=0 -map_chapters -1"
                        + " file:part.mp4");
        assertThat(CapturedLog.of(() -> Recipes.trim(surround, FIVE, SEVEN, Path.of("part.mp4"))))
                .contains("Subtitles are left out of part.mp4");
        assertThat(CapturedLog.of(() -> Recipes.trim(silent, FIVE, SEVEN, Path.of("part.mp4")))).isEmpty();
    }

    @Test
    void encodesOnTheGraphicsCard() {
        MediaInfo film = lasting(Duration.ofSeconds(20));
        VideoEncoder card = TestCards.nvidia(VideoCodec.H264);

        assertThat(argumentsOf(Recipes.trim(film, FIVE, SEVEN, Path.of("part.mp4"), card)))
                .contains("-c:v h264_nvenc", "-cq 18");
        assertThat(argumentsOf(Recipes.join(List.of(film, film), Path.of("all.mp4"), card)))
                .contains("-c:v h264_nvenc", "-cq 18");
        VideoEncoder amd = TestCards.amdOnLinux(VideoCodec.H264);
        assertThat(String.join(" ", Recipes.trim(film, FIVE, SEVEN, Path.of("part.mp4"), amd).arguments()))
                .contains("-vaapi_device " + TestCards.AMD_CARD, "-qp 18",
                "-vf fps=25:start_time=0,format=nv12,hwupload ");
        assertThat(String.join(" ", Recipes.join(List.of(film, film), Path.of("all.mp4"), amd).arguments()))
                .contains(";[v]null,format=nv12,hwupload[card] ", " -map [card] ").doesNotContain("-vf");
        VideoEncoder other = VideoEncoder.onProcessor(VideoCodec.H265);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trim(film, FIVE, SEVEN, Path.of("part.mp4"), other))
                .withMessage("A recipe needs an encoder for H264, but this one is for H265.");
    }

    @Test
    void cutsFastByCopying() {
        FFmpegCommand command = Recipes.trimFast(lasting(Duration.ofSeconds(20)), FIVE, SEVEN, Path.of("part.webm"));

        assertThat(command.arguments()).containsSequence("-abort_on", "empty_output");
        assertThat(withoutFixed(command)).isEqualTo("-ss 5 -i file:film.mkv -map 0:0 -map 0:1 -c:v copy -c:a copy -t 2"
                + " -map_chapters -1 file:part.webm");
    }

    @Test
    void cutsSoundFiles() {
        assertThat(argumentsOf(Recipes.trim(song("a.mp3", "mp3"), FIVE, SEVEN, Path.of("part.mp3"))))
                .isEqualTo("-ss 5 -i file:a.mp3 -map 0:0 -c:a libmp3lame -b:a 192k -t 2 -map_chapters -1"
                + " file:part.mp3");
        assertThat(withoutFixed(Recipes.trimFast(song("a.mp3", "mp3"), FIVE, SEVEN, Path.of("part.mp3"))))
                .isEqualTo("-ss 5 -i file:a.mp3 -map 0:0 -c:a copy -t 2 -map_chapters -1 file:part.mp3");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trimFast(song("a.mp3", "mp3"), FIVE, SEVEN, Path.of("part.m4a")))
                .withMessage("The sound of a.mp3 doesn't fit into part.m4a as it is. Keep the ending, or cut it"
                + " exactly.");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trimFast(song("a.flac", "flac"), FIVE, SEVEN, Path.of("part.flac")))
                .withMessageContaining("Cut it exactly instead, which loses nothing either.");
        assertThatIllegalArgumentException()
                .as("FFmpeg reports success")
                .isThrownBy(() -> Recipes.trimFast(song("a.mp3", "mp3"), Duration.ofSeconds(20), Duration.ofSeconds(21),
                        Path.of("part.mp3")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trim(song("a.mp3", "mp3"), Duration.ofSeconds(20), Duration.ofSeconds(21),
                        Path.of("part.mp3")))
                .withMessage("a.mp3 ends at 0:20, so no part can start at 0:20. Choose an earlier start.");
    }

    @ParameterizedTest
    @CsvSource({
        "PT-1S, PT5S,  The start of a part must not be negative",
        "PT5S,  PT5S,  'The end of a part must be after its start, but it goes from 0:05 to 0:05.'",
        "PT5S,  PT4S,  'The end of a part must be after its start, but it goes from 0:05 to 0:04.'",
        "PT20S, PT21S, 'The picture of film.mkv ends at 0:20, so no part can start at 0:20.'"
    })
    void refusesPartsThatAreNotInTheFilm(Duration from, Duration to, String message) {
        MediaInfo film = lasting(Duration.ofSeconds(20));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trim(film, from, to, Path.of("part.mp4")))
                .withMessageStartingWith(message);
        assertThatIllegalArgumentException().isThrownBy(() -> Recipes.trimFast(film, from, to, Path.of("part.mp4")));
    }

    @Test
    void cutsUpToTheEndOrBeyond() {
        MediaInfo film = lasting(Duration.ofSeconds(20));

        assertThat(argumentsOf(Recipes.trim(film, Duration.ZERO, Duration.ofSeconds(30), Path.of("part.mp4"))))
                .startsWith("-i ").contains(" -t 30 ");
        assertThat(Recipes.trim(film, Duration.ofMillis(19_970), Duration.ofSeconds(20), Path.of("part.mp4")))
                .isNotNull();
    }

    /** FFmpeg reports success for these, but the file would show nothing. */
    @Test
    void refusesFastPartsWithoutAPicture() {
        MediaInfo film = lasting(Duration.ofSeconds(20));
        Duration end = Duration.ofSeconds(21);

        assertThat(Recipes.trimFast(film, Duration.ofMillis(19_959), end, Path.of("part.mp4"))).isNotNull();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trimFast(film, Duration.ofMillis(19_960), end, Path.of("part.mp4")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trimFast(in("mpegts", film), FIVE, SEVEN, Path.of("part.mp4")))
                .withMessageContaining("Cut it exactly instead.");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trimFast(in("mpeg", film), FIVE, SEVEN, Path.of("part.mp4")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trimFast(lasting(null), FIVE, SEVEN, Path.of("part.mp4")))
                .withMessageStartingWith("The length of film.mkv is unknown");
        assertThat(Recipes.trimFast(lasting(null), Duration.ZERO, SEVEN, Path.of("part.mp4"))).isNotNull();
        assertThat(Recipes.trim(lasting(null), FIVE, SEVEN, Path.of("part.mp4"))).isNotNull();
    }

    @Test
    void refusesEndingsThatCannotHoldTheFilm() {
        MediaInfo film = lasting(Duration.ofSeconds(20));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trim(film, FIVE, SEVEN, Path.of("part.webm")))
                .withMessage("The name of a film must end in .mp4, .m4v, .mov or .mkv, but this one is \"part.webm\".");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.trimFast(film, FIVE, SEVEN, Path.of("part.avi")))
                .withMessageContaining(".mkv or .webm");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.join(List.of(film, film), Path.of("all.mp3")))
                .withMessageContaining("must end in .mp4");
    }

    @Test
    void joinsFilmsLikeTheFirstOne() {
        MediaInfo first = lasting(Duration.ofSeconds(20));
        MediaInfo upright = Films.of(Input.of(Path.of("phone.mov")),
                sound(0, "aac", 1), Films.video(1, 1280, 720, Rotation.CLOCKWISE_90, Map.of()));
        MediaInfo silent = Films.of(Input.of(Path.of("silent.mp4")), Films.video(0, 640, 360));

        assertThat(argumentsOf(Recipes.join(List.of(first, upright, silent), Path.of("all.mp4")))).isEqualTo(
                "-filter_complex "
                        + "[0:0]scale=1920:1080,setsar=1,pad=1920:1080:-1:-1,fps=25.0:start_time=0,format=yuv420p[v0];"
                        + "[0:1]aresample=48000:async=1:first_pts=0,"
                        + "aformat=sample_fmts=fltp:channel_layouts=stereo[a0];"
                        + "[1:1]scale=608:1080,setsar=1,pad=1920:1080:-1:-1,fps=25.0:start_time=0,format=yuv420p[v1];"
                        + "[1:0]aresample=48000:async=1:first_pts=0,"
                        + "aformat=sample_fmts=fltp:channel_layouts=stereo[a1];"
                        + "[2:0]scale=1920:1080,setsar=1,pad=1920:1080:-1:-1,fps=25.0:start_time=0,format=yuv420p[v2];"
                        + "anullsrc=r=48000:cl=stereo,atrim=duration=20[a2];"
                        + "[v0][a0][v1][a1][v2][a2]concat=n=3:v=1:a=1[v][a]"
                        + " -i file:film.mkv -i file:phone.mov -i file:silent.mp4"
                        + " -c:v libx264 -crf 18 -pix_fmt yuv420p -c:a aac -b:a 192k -map [v] -map [a] -map_chapters -1"
                        + " file:all.mp4");
    }

    @Test
    void joinsFilmsWithoutSound() {
        MediaInfo silent = in("matroska,webm", Films.info(Films.video(0, 641, 361)));

        assertThat(argumentsOf(Recipes.join(List.of(silent, silent), Path.of("all.mkv"))))
                .contains("pad=640:360:", "[v0][v1]concat=n=2:v=1:a=0[v] ", " -map [v] ")
                .doesNotContain("anullsrc", "-c:a", "[a]");
    }

    @Test
    void refusesFilmsThatCannotBeJoined() {
        MediaInfo film = lasting(Duration.ofSeconds(20));
        MediaInfo endless = new MediaInfo(film.input(), "any", Optional.empty(), OptionalLong.empty(),
                OptionalLong.empty(), List.of(Films.video(0, 640, 360)), List.of(), Map.of(), Map.of(), "{}");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.join(List.of(film), Path.of("all.mp4")))
                .withMessage("From 2 to 50 films can be joined, but not 1.");
        assertThat(Recipes.join(Collections.nCopies(50, film), Path.of("all.mp4"))).isNotNull();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.join(Collections.nCopies(51, film), Path.of("all.mp4")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.join(List.of(film, song("a.mp3", "mp3")), Path.of("all.mp4")))
                .withMessage("a.mp3 has no picture. Only films can be joined.");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.join(List.of(film, endless), Path.of("all.mp4")))
                .withMessageContaining("its length is unknown");
        assertThat(Recipes.join(List.of(endless, endless), Path.of("all.mp4"))).isNotNull();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.join(List.of(song("b.mkv", "aac"), film), Path.of("all.mp4")));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Recipes.join(List.of(endless, film), Path.of("./film.mkv")))
                .withMessageStartingWith("The target is the input itself");
    }

    @Test
    void leavesOutTracksThatEndBeforeAFastPart() {
        AudioStream ended = new AudioStream(1, Optional.of("aac"), 48000, 2, Optional.empty(), OptionalLong.empty(),
                Set.of(), Map.of(), Map.of("start_time", "0.000000", "duration", "5.000000"));
        MediaInfo film = Films.info(Films.video(0, 1920, 1080), ended, sound(2, "aac", 2));

        assertThat(withoutFixed(Recipes.trimFast(film, FIVE, SEVEN, Path.of("part.mkv"))))
                .contains("-map 0:0 -map 0:2 -c");
        assertThat(withoutFixed(Recipes.trimFast(film, Duration.ofMillis(4999), SEVEN, Path.of("part.mkv"))))
                .contains("-map 0:0 -map 0:1 -map 0:2 -c");
    }

    /** FFmpeg 9.1 can encode mono for ever at a low rate. */
    @Test
    void raisesALowSampleRateOfMono() {
        AudioStream voice = new AudioStream(1, Optional.of("pcm_s16le"), 16_000, 1, Optional.empty(),
                OptionalLong.empty(), Set.of(), Map.of(), Map.of());
        MediaInfo film = Films.info(Films.video(0, 1920, 1080), voice, sound(2, "aac", 1));

        assertThat(argumentsOf(Recipes.trim(film, FIVE, SEVEN, Path.of("part.mp4"))))
                .contains(" -b:a:0 96k -ar:a:0 48000 -b:a:1 96k ");
        assertThat(argumentsOf(Recipes.audioOnly(film, Path.of("a.m4a")))).contains("-c:a aac -b:a 96k -ar 48000 ");
        assertThat(argumentsOf(Recipes.audioOnly(film, Path.of("a.mp3")))).doesNotContain("-ar");
    }

    /** The average, what the film claims, and the rate that it gets. */
    @ParameterizedTest
    @CsvSource({
        "25,    25/1,       25/1",
        "29.97, 30000/1001, 30000/1001",
        "240,   240/1,      240/1",
        "0.2,   1/5,        30",
        "3,     30/1,       30/1",
        "3,     90000/1,    60",
        "25,    50/1,       25",
        "52.4,  30/1,       60",
        "31,    30/1,       31",
        "25,    0/0,        25",
        "25,    '',         25",
        ",      '',         30"
    })
    void givesAPartASteadyRate(Double average, String claimed, String rate) {
        VideoStream video = new VideoStream(0, Optional.of("h264"), 1920, 1080, Rotation.NONE,
                average == null ? OptionalDouble.empty() : OptionalDouble.of(average), Optional.empty(),
                OptionalLong.empty(), Set.of(), Map.of(), Map.of("r_frame_rate", claimed));

        assertThat(argumentsOf(Recipes.trim(Films.info(video), FIVE, SEVEN, Path.of("part.mp4"))))
                .contains(" -vf fps=" + rate + ":start_time=0 ");
    }

    /** A third of a picture earlier, so that rounding can't tip some pictures to the other side. */
    @ParameterizedTest
    @CsvSource({
        "PT1.05S,  0,     true", "PT1.01S, 0, false", "PT1.02S, 0, true", "PT1.03S, 0, false",
        "PT1S,     0.015, true", "PT1S, 0, false"
    })
    void keepsAwayFromHalfPictures(Duration from, String startOfThePicture, boolean isMoved) {
        VideoStream video = new VideoStream(0, Optional.of("h264"), 1920, 1080, Rotation.NONE, OptionalDouble.of(30),
                Optional.empty(), OptionalLong.empty(), Set.of(), Map.of(),
                Map.of("r_frame_rate", "30/1", "start_time", startOfThePicture));

        assertThat(argumentsOf(Recipes.trim(Films.info(video), from, FIVE, Path.of("part.mp4"))))
                .contains(isMoved ? " -vf settb=AVTB,setpts=PTS-0.011111/TB,fps=30/1:start_time=0 "
                        : " -vf fps=30/1:start_time=0 ");
    }

    @ParameterizedTest
    @CsvSource({"641, 360", "640, 361"})
    void makesOddSizesEven(int width, int height) {
        assertThat(argumentsOf(Recipes.trim(Films.info(Films.video(0, width, height)), FIVE, SEVEN, Path.of("p.mp4"))))
                .contains(" -vf fps=25:start_time=0,crop=trunc(iw/2)*2:trunc(ih/2)*2:0:0 ");
    }

    @ParameterizedTest
    @CsvSource({"part.mp4, true", "part.m4v, true", "part.mov, true", "part.mkv, false"})
    void namesH265AsApplePlayersNeedIt(String target, boolean isNamed) {
        VideoStream video = new VideoStream(0, Optional.of("hevc"), 1920, 1080, Rotation.NONE, OptionalDouble.of(25),
                Optional.empty(), OptionalLong.empty(), Set.of(), Map.of(), Map.of());

        String arguments = withoutFixed(Recipes.trimFast(Films.info(video), Duration.ZERO, SEVEN, Path.of(target)));

        assertThat(arguments.contains(" -tag:v hvc1 ")).isEqualTo(isNamed);
        assertThat(arguments.contains(" -f mp4 ")).isEqualTo(target.endsWith(".m4v"));
    }

    @Test
    void warnsAboutPartsAndJoinedFilms() {
        MediaInfo film = Films.info(
                Films.video(0, 1920, 1080, Rotation.NONE,
                Map.of("color_transfer", "arib-std-b67", "color_space", "ipt-c2")),
                sound(1, "aac", 2), Films.subtitles(2, "subrip"));

        assertThat(CapturedLog.of(() -> Recipes.trim(film, FIVE, SEVEN, Path.of("part.mp4"))))
                .contains("HLG", "look wrong");
        assertThat(CapturedLog.of(() -> Recipes.join(List.of(film, film), Path.of("all.mp4"))))
                .contains("HLG", "look wrong", "Subtitles are left out of all.mp4. Tracks: 2.");
    }

    @Test
    void joinsWithAtMostSixtyPicturesPerSecond() {
        assertThat(joinedLike(OptionalDouble.of(1000))).contains("fps=60.0:");
        assertThat(joinedLike(OptionalDouble.empty())).contains("fps=30.0:");
    }

    private static String joinedLike(OptionalDouble frameRate) {
        MediaInfo film = Films.info(new VideoStream(0, Optional.of("h264"), 1920, 1080, Rotation.NONE, frameRate,
                Optional.empty(), OptionalLong.empty(), Set.of(), Map.of(), Map.of()));
        return argumentsOf(Recipes.join(List.of(film, film), Path.of("all.mp4")));
    }

    /** FFmpeg doesn't understand the digits of every language. */
    @Test
    void writesDigitsThatFFmpegUnderstands() {
        MediaInfo film = lasting(Duration.ofSeconds(20));
        String expected = argumentsOf(Recipes.join(List.of(film, film), Path.of("all.mp4")));
        Locale before = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"));
        try {
            assertThat("%d".formatted(1)).as("this language has its own digits").isNotEqualTo("1");
            assertThat(argumentsOf(Recipes.join(List.of(film, film), Path.of("all.mp4")))).isEqualTo(expected);
            assertThat(Recipes.thumbnailFiles(1, Path.of("p.jpg"))).containsExactly(Path.of("p-1.jpg"));
            assertThat(ClockTime.of(Duration.ofMillis(3_723_500))).isEqualTo("1:02:03.5");
        } finally {
            Locale.setDefault(before);
        }
    }

    @Test
    void aThumbnailCanBeSmaller() {
        MediaInfo film = Films.info(Films.video(0, 1920, 1080));

        assertThat(argumentsOf(Recipes.smallThumbnail(film, 640, Path.of("a.jpg"))))
                .isNotEqualTo(argumentsOf(Recipes.thumbnail(film, Path.of("a.jpg"))))
                .contains("scale=640:360");
    }
}
