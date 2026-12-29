package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.metopsis.core.HlsPicture.Dimensions;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/** Which pictures and tracks an HLS package gets. */
class HlsPlanTest {

    private static final Set<HlsSize> ALL = EnumSet.allOf(HlsSize.class);

    @Test
    void makesEachSizeThatIsNotLargerThanTheFilm() {
        assertThat(HlsPicture.of(video(1920, 1080), ALL)).containsExactly(
                picture(HlsSize.P1080, 1920, 1080), picture(HlsSize.P720, 1280, 720),
                picture(HlsSize.P480, 854, 480), picture(HlsSize.P360, 640, 360), picture(HlsSize.P240, 426, 240));
    }

    @Test
    void keepsTheShapeOfThePicture() {
        assertThat(HlsPicture.of(video(3840, 1600), Set.of(HlsSize.P1080, HlsSize.P720))).containsExactly(
                picture(HlsSize.P1080, 1920, 800), picture(HlsSize.P720, 1280, 534));
        assertThat(HlsPicture.of(video(1440, 1080), Set.of(HlsSize.P720)))
                .containsExactly(picture(HlsSize.P720, 960, 720));
    }

    @Test
    void usesTheFilmsOwnSizeOnceIfThatIsSmaller() {
        assertThat(HlsPicture.of(video(1000, 700), ALL)).startsWith(
                picture(HlsSize.P720, 1000, 700), picture(HlsSize.P480, 686, 480));
        assertThat(HlsPicture.of(video(320, 180), Set.of(HlsSize.P1080, HlsSize.P720)))
                .containsExactly(picture(HlsSize.P720, 320, 180));
        assertThat(HlsPicture.of(video(641, 361), Set.of(HlsSize.P480)))
                .containsExactly(picture(HlsSize.P480, 640, 360));
    }

    @ParameterizedTest
    @CsvSource({
        "CLOCKWISE_90, 720, 1280", "CLOCKWISE_270, 720, 1280", "NONE, 1280, 720", "CLOCKWISE_180, 1280, 720",
        "OTHER, 1280, 720"
    })
    void turnsTheSizeWithThePicture(Rotation rotation, int width, int height) {
        assertThat(HlsPicture.of(video(1920, 1080, rotation, "1:1"), Set.of(HlsSize.P720)))
                .containsExactly(picture(HlsSize.P720, width, height));
    }

    @ParameterizedTest
    @CsvSource({"64:45, 1024", "0:1, 720", "nonsense, 720", "1:1, 720"})
    void makesPixelsSquare(String pixelShape, int width) {
        assertThat(HlsPicture.of(video(720, 576, Rotation.NONE, pixelShape), Set.of(HlsSize.P1080)))
                .containsExactly(picture(HlsSize.P1080, width, 576));
    }

    @Test
    void saysIfTheSizeOfTheFilmIsUnknown() {
        assertThatThrownBy(() -> packageOf(Films.video(0, 0, 0)).plan())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no width and height")
                .hasMessageContaining("withoutVideo()");
    }

    @ParameterizedTest
    @CsvSource({
        "eng, en, English", "ger, de, German", "deu, de, German", "sr-Latn, sr-Latn, Serbian (Latin)",
        "EN, en, English", "haw, haw, Hawaiian", "qqq, qqq, qqq", "chi, zh, Chinese",
        "yid, yi, Yiddish", "iw, he, Hebrew", "heb, he, Hebrew", "ind, id, Indonesian"
    })
    void shortensLanguages(String stated, String code, String name) {
        LanguageCode language = LanguageCode.of(stated).orElseThrow();
        assertThat(language.code()).isEqualTo(code);
        assertThat(language.englishName()).isEqualTo(name);
    }

    @ParameterizedTest
    @CsvSource({"english", "e", "'e\"n'", "'de,fr'"})
    void ignoresWhatIsNoLanguage(String stated) {
        assertThat(LanguageCode.of(stated)).isEmpty();
    }

    @Test
    void namesTracksByTitleOrLanguageOrNumber() {
        List<HlsTrack<AudioStream>> tracks = tracks(
                audio(1, Map.of("title", "Director")), audio(2, Map.of("language", "eng")),
                audio(3, Map.of("language", "en")), audio(4, Map.of()));
        assertThat(tracks).extracting(HlsTrack::name).containsExactly("Director", "English", "English (2)", "Audio 4");
        assertThat(tracks).extracting(HlsTrack::folder).containsExactly("1", "2", "3", "4");
        assertThat(tracks.get(2).language()).contains(new LanguageCode("en"));
    }

    @Test
    void keepsNamesReadableForPlayers() {
        assertThat(tracks(audio(1, Map.of("title", "The \"best\"\ncut")), audio(2, Map.of("title", "The 'best' cut"))))
                .extracting(HlsTrack::name).containsExactly("The 'best' cut", "The 'best' cut (2)");
    }

    @Test
    void choosesOneDefault() {
        AudioStream plain = audio(1, Map.of());
        AudioStream marked = audio(2, Map.of(), Disposition.DEFAULT);
        AudioStream alsoMarked = audio(3, Map.of(), Disposition.DEFAULT);

        assertThat(HlsTrack.markedOrFirst(List.of(plain, marked, alsoMarked))).contains(marked);
        assertThat(HlsTrack.markedOrFirst(List.of(plain, plain))).contains(plain);
        assertThat(HlsTrack.markedOrFirst(List.of())).isEmpty();
        assertThat(packageOf(video(640, 360), plain, marked).plan().audio())
                .extracting(HlsTrack::isDefault).containsExactly(false, true);
        assertThat(packageOf(video(640, 360), Films.subtitles(1, "ass", Disposition.DEFAULT)).plan().subtitles())
                .extracting(HlsTrack::isDefault).containsExactly(false);
    }

    /** In folders that are called like their streams. */
    private static List<HlsTrack<AudioStream>> tracks(AudioStream... streams) {
        return HlsTrack.of(
                List.of(streams),
                Stream.of(streams).collect(Collectors.toMap(Function.identity(), track -> "" + track.index())),
                "Audio", Optional.empty());
    }

    @Test
    void makesTheFirstChosenTrackTheDefault() {
        AudioStream english = audio(1, Map.of("language", "eng"), Disposition.DEFAULT);
        AudioStream german = audio(2, Map.of("language", "ger"));
        HlsPackage hls = packageOf(video(640, 360), english, german).audioTracks(List.of(german, english));

        assertThat(hls.plan().audio()).extracting(HlsTrack::folder, HlsTrack::isDefault)
                .containsExactly(tuple("audio/de", true), tuple("audio/en", false));
        assertThat(hls.audioTracks(List.of()).plan().audio()).isEmpty();
    }

    @Test
    void numbersTracksOfOneLanguage() {
        HlsPackage hls = packageOf(
                video(640, 360), audio(1, Map.of("language", "eng")), audio(2, Map.of("language", "en")),
                audio(3, Map.of("language", "pt-BR")), audio(4, Map.of("language", "EN")));
        assertThat(audioFolders(hls)).containsExactly("audio/en", "audio/en-2", "audio/pt-br", "audio/en-3");
        assertThat(audioFolders(hls.audioFolders("{language}/sound")))
                .containsExactly("en/sound", "en/sound-2", "pt-br/sound", "en/sound-3");
        assertThat(audioFolders(hls.audioFolders("sound." + HlsFolderPart.NUMBER)))
                .containsExactly("sound.1", "sound.2", "sound.3", "sound.4");
        assertThat(audioFolders(hls.audioFolders("sound"))).containsExactly("sound", "sound-2", "sound-3", "sound-4");
    }

    @Test
    void keepsFoldersWhateverIsChosen() {
        AudioStream commentary = audio(2, Map.of("language", "eng"));
        HlsPackage hls = packageOf(video(640, 360), audio(1, Map.of("language", "eng")), commentary);
        assertThat(audioFolders(hls.audioTracks(List.of(commentary)))).containsExactly("audio/en-2");
    }

    @Test
    void doesNotCountSubtitlesThatCannotBeConverted() {
        HlsPackage hls = packageOf(
                video(640, 360), Films.subtitles(1, "hdmv_pgs_subtitle"), Films.subtitles(2, "ass"));
        assertThat(hls.withoutUnsupportedSubtitles().plan().subtitles())
                .extracting(HlsTrack::folder).containsExactly("subtitles/en");
        assertThat(hls.withoutUnsupportedSubtitles().subtitleFolders("{number}").plan().subtitles())
                .extracting(HlsTrack::folder).containsExactly("1");
    }

    @ParameterizedTest
    @CsvSource({
        "con, x-con", "aux, x-aux", "NUL, x-nul", "english, und", "en-US, en-us",
        "en-aaaaaaaa-bbbbbbbb-cccccccc-dddddddd, en"
    })
    void namesFoldersByLanguage(String stated, String name) {
        assertThat(audioFolders(packageOf(video(640, 360), audio(1, Map.of("language", stated)))))
                .containsExactly("audio/" + name);
    }

    private static List<String> audioFolders(HlsPackage hls) {
        return hls.plan().audio().stream().map(HlsTrack::folder).toList();
    }

    @Test
    void refusesFoldersThatCannotBeTogether() {
        HlsPackage hls = packageOf(
                video(640, 360), audio(1, Map.of("language", "eng")), Films.subtitles(2, "ass"));
        refuses(hls.audioFolders("media/{language}").subtitleFolders("media/{language}"),
                "Two tracks would share the folder \"media/en\"");
        refuses(hls.audioFolders("subtitles"), "\"subtitles/en\" would be inside \"subtitles\"");
        refuses(hls.audioFolders("Subtitles/sound"), "\"Subtitles\" and \"subtitles\" differ only in capital letters");
        refuses(hls.audioFolders("com{number}"), "Windows reserves the name \"com1\"");
        refuses(hls.audioFolders("a".repeat(98) + "{language}").subtitleFolders("b{number}")
                .videoFolders("v/{quality}"),
                null);
        refuses(hls.audioFolders("a".repeat(99) + "{language}"), "more than 100 characters");
    }

    /** @param reason null if it is fine */
    private static void refuses(HlsPackage hls, String reason) {
        if (reason == null) {
            assertThat(hls.plan()).isNotNull();
        } else {
            assertThatThrownBy(hls::plan).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(reason);
        }
    }

    @Test
    void looksOnlyAtChosenSubtitles() {
        SubtitleStream pictures = Films.subtitles(1, "hdmv_pgs_subtitle");
        SubtitleStream text = Films.subtitles(2, "ass");
        HlsPackage hls = packageOf(video(640, 360), pictures, text);
        assertThat(hls.subtitleTracks(List.of(text)).plan().subtitles()).hasSize(1);
        refuses(hls.subtitleTracks(List.of(pictures, text)), "stream 1 (hdmv_pgs_subtitle, eng). Call without");
        assertThat(hls.withoutUnsupportedSubtitles().subtitleTracks(List.of(pictures, text)).plan().subtitles())
                .hasSize(1);
    }

    @Test
    void takesSoundWithoutAPicture() {
        AudioStream sound = audio(1, Map.of());
        List<String> expected = new ArrayList<>(List.of("-i", "file:a.mkv"));
        expected.addAll(audio("0:1", "2", "audio/und"));
        refuses(packageOf(Films.coverArt(0), sound), "Call withoutVideo()");
        assertThat(ownArguments(packageOf(Films.coverArt(0), sound).withoutVideo()))
                .containsExactlyElementsOf(expected);
        assertThat(ownArguments(packageOf(video(640, 360), sound).withoutVideo())).containsExactlyElementsOf(expected);
        assertThat(ownArguments(packageOf(Films.video(0, 0, 0), sound).withoutVideo()))
                .containsExactlyElementsOf(expected);
    }

    @Test
    void refusesAPackageWithNothingToPlay() {
        HlsPackage hls = packageOf(video(640, 360), audio(1, Map.of()), Films.subtitles(2, "ass")).withoutVideo();
        refuses(hls.audioTracks(List.of()), "neither video nor sound");
        refuses(packageOf(video(640, 360)).withoutVideo(), "neither video nor sound");
        refuses(packageOf(Films.subtitles(0, "ass")).withoutVideo(), "neither video nor sound");
        assertThatThrownBy(() -> packageOf(Films.coverArt(0)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("needs video or sound");
    }

    @Test
    void takesOneRunForEverything() {
        MediaInfo info = Films.info(
                Films.video(0, 1920, 1080), Films.audio(1, 6, Map.of()), Films.audio(2, 1, Map.of()),
                Films.subtitles(3, "subrip"));
        HlsPackage hls = HlsPackage.of(Input.of(Path.of("film.mkv")), info, Path.of("out"))
                .sizes(HlsSize.P1080, HlsSize.P480)
                .preset(Preset.FAST);

        List<String> expected = new ArrayList<>(List.of(
                "-filter_complex", "[0:0]split=2[in0][in1];[in0]scale=1920:1080,setsar=1[out0];"
                        + "[in1]scale=854:480,setsar=1[out1]",
                "-i", "file:film.mkv"));
        expected.addAll(video("[out0]", "6000k", "12000k", "video/1080p"));
        expected.addAll(video("[out1]", "1500k", "3000k", "video/480p"));
        expected.addAll(audio("0:1", "2", "audio/und"));
        expected.addAll(audio("0:2", "1", "audio/und-2"));
        expected.addAll(List.of(
                "-map", "0:3", "-c:s", "webvtt",
                "-map_metadata", "-1", "-map_chapters", "-1", "-output_ts_offset", "10",
                "-avoid_negative_ts", "disabled", "file:out/subtitles/en/subtitles.vtt"));
        assertThat(ownArguments(hls)).containsExactlyElementsOf(expected);
    }

    @Test
    void asksTheGraphicsCardForKeyFramesThatStartASegment() {
        HlsPackage hls = packageOf(video(640, 360)).videoEncoder(TestCards.nvidia(VideoCodec.H264));

        List<String> onProcessor = ownArguments(packageOf(video(640, 360)));
        List<String> expected = new ArrayList<>(onProcessor);
        replace(expected, List.of("-c:v", "libx264", "-crf", "23", "-preset", "medium"), List.of(
                "-c:v", "h264_nvenc", "-rc", "vbr", "-cq", "23", "-b:v", "0", "-preset", "p4"));
        replace(expected, List.of("-sc_threshold", "0"), List.of("-forced-idr", "1"));
        assertThat(ownArguments(hls)).containsExactlyElementsOf(expected);
    }

    @Test
    void needsMoreForH265() {
        List<String> expected = new ArrayList<>(ownArguments(packageOf(video(640, 360))));
        replace(expected, List.of("-c:v", "libx264", "-crf", "23"), List.of("-c:v", "libx265", "-crf", "28"));
        replace(expected, List.of("800k", "-bufsize", "1600k"), List.of("560k", "-bufsize", "1120k"));
        replace(expected, List.of("-sc_threshold", "0"), List.of("-x265-params", "open-gop=0:min-keyint=1"));
        replace(expected, List.of("-fpsmax"), List.of("-tag:v", "hvc1", "-fpsmax"));

        assertThat(ownArguments(packageOf(video(640, 360)).videoCodec(VideoCodec.H265)))
                .containsExactlyElementsOf(expected);
    }

    /** libaom refuses a highest rate, and has other names for its speed. */
    @Test
    void givesAv1ItsLimitAsTheBitrate() {
        List<String> arguments = ownArguments(packageOf(video(640, 360)).videoCodec(VideoCodec.AV1));

        assertThat(arguments).containsSequence("-crf", "35", "-b:v", "400k").contains("libaom-av1")
                .doesNotContain("-maxrate", "-preset", "-sc_threshold");
        assertThat(ownArguments(packageOf(video(640, 360)).videoEncoder(TestCards.nvidia(VideoCodec.AV1))))
                .contains("av1_nvenc", "-maxrate").doesNotContain("-preset");
    }

    @Test
    void refusesNewCodecsInOldSegments() {
        HlsPackage hls = packageOf(video(640, 360)).segmentFormat(HlsSegmentFormat.MPEG_TS).videoCodec(VideoCodec.H265);

        refuses(hls, "H265 can't be in MPEG_TS segments");
        assertThat(hls.videoCodec(VideoCodec.H264).plan().pictures()).isNotEmpty();
    }

    @Test
    void copiesThePicture() {
        HlsPackage hls = packageOf(Films.film("hevc", "yuv420p", Rotation.NONE, Map.of())).copyVideo();

        assertThat(hls.plan().pictures()).containsExactly(picture(HlsSize.P1080, 1920, 800));
        assertThat(ownArguments(hls)).containsSequence("-map", "0:0", "-c:v", "copy").containsSequence("-tag:v", "hvc1")
                .doesNotContain("-filter_complex", "-crf", "-force_key_frames", "-fpsmax");
        refuses(hls.segmentFormat(HlsSegmentFormat.MPEG_TS), "H265 can't be in MPEG_TS");
        assertThat(hls.plan().settings().copiesVideo()).isTrue();
    }

    @Test
    void cannotCopyFromTheMiddle() {
        MediaInfo info = Films.info(Films.film("h264", "yuv420p", Rotation.NONE, Map.of()));

        refuses(HlsPackage.of(info.input().startAt(Duration.ofSeconds(1)), info, Path.of("out")).copyVideo(),
                "Recipes.trimFast");
    }

    static Stream<Arguments> filmsThatNeedEncoding() {
        return Stream.of(
                Arguments.of(Films.film("vp9", "yuv420p", Rotation.NONE, Map.of()), "vp9"),
                Arguments.of(Films.film("h264", "yuv422p", Rotation.NONE, Map.of()), "yuv422p"),
                Arguments.of(Films.film("hevc", "yuv420p10le", Rotation.NONE, Map.of()), "yuv420p10le"),
                Arguments.of(Films.film("hevc", "yuv420p", Rotation.NONE, Map.of("color_transfer", "smpte2084")),
                "HDR"), Arguments.of(Films.film("h264", "yuv420p", Rotation.CLOCKWISE_90, Map.of()), "turned"),
                Arguments.of(Films.film("h264", "yuv420p", Rotation.NONE, Map.of("field_order", "tt")), "interlaced"));
    }

    @ParameterizedTest
    @MethodSource("filmsThatNeedEncoding")
    void saysWhyAFilmCannotBeCopied(VideoStream film, String reason) {
        HlsPackage hls = packageOf(film);

        assertThatThrownBy(hls::copyVideo).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContainingAll("can't be copied", reason, "Leave out copyVideo()");
    }

    @Test
    void cannotCopySoundOnly() {
        assertThatThrownBy(() -> packageOf(Films.audio(0, 2, Map.of())).copyVideo())
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no video");
    }

    /** They can't combine a quality with the highest bitrate that the connection of a player allows. */
    @Test
    void givesAppleAndAmdAnAverageBitrate() {
        List<String> onProcessor = ownArguments(packageOf(video(640, 360)));
        List<String> old = List.of(
                "-c:v", "libx264", "-crf", "23", "-preset", "medium", "-pix_fmt", "yuv420p", "-maxrate", "800k");
        List<String> noSceneCuts = List.of("-sc_threshold", "0");

        List<String> apple = new ArrayList<>(onProcessor);
        replace(apple, old, List.of("-c:v", "h264_videotoolbox", "-b:v", "533k", "-prio_speed", "0", "-g", "250",
                "-pix_fmt", "nv12", "-maxrate", "800k"));
        replace(apple, noSceneCuts, List.of());
        assertThat(ownArguments(packageOf(video(640, 360)).videoEncoder(TestCards.apple(VideoCodec.H264))))
                .containsExactlyElementsOf(apple);

        List<String> windows = new ArrayList<>(onProcessor);
        replace(windows, old, List.of("-c:v", "h264_amf", "-b:v", "533k", "-quality", "balanced", "-forced_idr", "1",
                "-pix_fmt", "nv12", "-maxrate", "800k"));
        replace(windows, noSceneCuts, List.of("-g", "0"));
        assertThat(ownArguments(packageOf(video(640, 360)).videoEncoder(TestCards.amdOnWindows(VideoCodec.H264))))
                .containsExactlyElementsOf(windows);
    }

    @Test
    void uploadsEverySizeForAmdOnLinux() {
        List<String> arguments = ownArguments(
                packageOf(video(1920, 1080)).videoEncoder(TestCards.amdOnLinux(VideoCodec.H264)));

        assertThat(arguments).containsOnlyOnce("-vaapi_device").doesNotContain("-vf", "-pix_fmt", "-preset")
                .containsSequence("-c:v", "h264_vaapi", "-b:v", "4000k", "-maxrate", "6000k", "-bufsize", "12000k");
        String filter = arguments.get(arguments.indexOf("-filter_complex") + 1);
        assertThat(filter.split(";")).hasSizeGreaterThan(2)
                .filteredOn(part -> part.startsWith("[in"))
                .allMatch(part -> part.contains("setsar=1,format=nv12,hwupload[out"));
    }

    private static void replace(List<String> arguments, List<String> old, List<String> changed) {
        int start = Collections.indexOfSubList(arguments, old);
        assertThat(start).as("%s in %s", old, arguments).isNotNegative();
        List<String> place = arguments.subList(start, start + old.size());
        place.clear();
        place.addAll(changed);
    }

    private static List<String> video(String source, String rate, String buffer, String folder) {
        return Stream.of(
                        List.of("-c:v", "libx264", "-crf", "23", "-preset", "fast", "-pix_fmt", "yuv420p", "-maxrate",
                        rate,
                                "-bufsize", buffer),
                        segments(folder),
                        List.of("-map", source, "-fpsmax", "60", "-force_key_frames", "expr:gte(t,n_forced*6)",
                        "-sc_threshold", "0", "file:out/" + folder + "/index.m3u8"))
                .flatMap(List::stream)
                .toList();
    }

    private static List<String> audio(String source, String channels, String folder) {
        return Stream.of(
                        List.of("-map", source, "-c:a", "aac", "-b:a", "128k", "-ac", channels),
                        segments(folder),
                        List.of("-af", "aresample=async=1:first_pts=0", "file:out/" + folder + "/index.m3u8"))
                .flatMap(List::stream)
                .toList();
    }

    private static List<String> segments(String folder) {
        return List.of(
                "-map_metadata", "-1", "-map_chapters", "-1", "-output_ts_offset", "10", "-f", "hls", "-hls_time", "6",
                "-hls_playlist_type", "vod", "-hls_segment_type", "fmp4", "-master_pl_name", "codec.m3u8",
                "-hls_segment_filename", "file:out/" + folder + "/%05d.m4s", "-hls_fmp4_init_filename", "init.mp4",
                "-hls_segment_options", "movflags=+frag_discont");
    }

    /** Without those that every command has. */
    private static List<String> ownArguments(HlsPackage hls) {
        List<String> arguments = hls.plan().command().arguments();
        return arguments.subList(arguments.indexOf("-n") + 1, arguments.size());
    }

    @Test
    void writesTransportStreamsWithoutDelay() {
        HlsPackage hls = HlsPackage.of(Input.of(Path.of("a.mp4")), Films.info(Films.video(0, 640, 360)), Path.of("out"))
                .segmentFormat(HlsSegmentFormat.MPEG_TS)
                .segmentLength(Duration.ofMillis(2500));
        assertThat(String.join(" ", ownArguments(hls)))
                .contains("-hls_segment_type mpegts", "out/video/360p/%05d.ts -muxdelay 0 -muxpreload 0",
                "-hls_time 2.5", "n_forced*2.5")
                .doesNotContain("init.mp4", "-hls_segment_options");
    }

    @Test
    void usesTheFirstVideoThatIsNoCoverArt() {
        HlsPackage hls = packageOf(Films.coverArt(0), Films.video(1, 640, 360), Films.video(2, 1920, 1080));
        assertThat(ownArguments(hls).get(1)).startsWith("[0:1]split");
    }

    @Test
    void namesSubtitlesThatCannotBeConverted() {
        SubtitleStream nameless = new SubtitleStream(5, Optional.empty(), Set.of(), Map.of(), Map.of());
        HlsPackage hls = packageOf(
                Films.video(0, 640, 360), Films.subtitles(1, "hdmv_pgs_subtitle"), Films.subtitles(2, "ass"),
                Films.subtitles(3, "ttml"), Films.subtitles(4, "newest"), nameless);
        assertThatThrownBy(hls::plan)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stream 1 (hdmv_pgs_subtitle, eng), stream 3 (ttml, eng), stream 4 (newest, eng),"
                        + " stream 5 (unknown format)")
                .hasMessageContaining("withoutUnsupportedSubtitles()");
        assertThat(hls.withoutUnsupportedSubtitles().plan().subtitles())
                .extracting(track -> track.stream().index()).containsExactly(2);
    }

    @Test
    void lowersOnlySampleRatesThatPhonesMayNotPlay() {
        AudioStream studio = new AudioStream(1, Optional.of("flac"), 96_000, 2, Optional.empty(),
                OptionalLong.empty(), Set.of(), Map.of(), Map.of());
        assertThat(ownArguments(packageOf(Films.video(0, 640, 360), studio))).containsSequence("-ar", "48000");
        assertThat(ownArguments(packageOf(Films.video(0, 640, 360), Films.audio(1, 2, Map.of()))))
                .doesNotContain("-ar");
    }

    /** FFmpeg 9.1 can encode mono for ever at a low rate. */
    @Test
    void raisesALowSampleRateOfMono() {
        for (int channels : List.of(1, 2)) {
            AudioStream voice = new AudioStream(1, Optional.of("pcm_s16le"), 32_000, channels, Optional.empty(),
                    OptionalLong.empty(), Set.of(), Map.of(), Map.of());
            List<String> arguments = ownArguments(packageOf(Films.video(0, 640, 360), voice));
            if (channels == 1) {
                assertThat(arguments).containsSequence("-ar", "48000");
            } else {
                assertThat(arguments).doesNotContain("-ar");
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"a%db, false", "a%vb, false", "a%%b, true", "a%05d, false", "100%, true", "50% down, true",
            "a%20b, true"})
    void refusesOnlyFoldersThatFFmpegWouldRename(String name, boolean isFine) {
        MediaInfo info = Films.info(Films.video(0, 640, 360));
        if (isFine) {
            assertThat(HlsPackage.of(Input.of(Path.of("a.mp4")), info, Path.of(name)).plan().folder())
                    .isEqualTo(Path.of(name));
        } else {
            assertThatThrownBy(() -> HlsPackage.of(Input.of(Path.of("a.mp4")), info, Path.of(name)))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(name);
        }
    }

    /** Without settings, and with a rate that FFmpeg 9.1 could hang at for mono. */
    @ParameterizedTest
    @CsvSource({
        "1, STEREO, 1, 128, 128", "2, STEREO, 2, 128, 192", "6, STEREO, 2, 128, 192", "0, STEREO, 2, 128, 192",
        "1, SURROUND_5_1, 1, 128, 128", "2, SURROUND_5_1, 2, 128, 192", "0, SURROUND_5_1, 2, 128, 192",
        "3, SURROUND_5_1, 6, 384, 192", "6, SURROUND_5_1, 6, 384, 192", "8, SURROUND_5_1, 6, 384, 192",
        "6, MONO, 1, 128, 128", "0, MONO, 1, 128, 128"
    })
    void givesTheSoundItsChannelsAndBitRate(
            int inFilm, HlsAudioChannels most, int channels, int usualKbps, int kbpsFor192) {
        HlsPackage hls = packageOf(Films.video(0, 640, 360), Films.audio(1, inFilm, Map.of())).maxAudioChannels(most);

        assertThat(ownArguments(hls)).containsSequence("-b:a", usualKbps + "k")
                .containsSequence("-ac", String.valueOf(channels));
        assertThat(ownArguments(hls.audioKbps(192))).containsSequence("-b:a", kbpsFor192 + "k");
        assertThat(ownArguments(hls.audioKbps(64))).containsSequence("-b:a", "64k");
        assertThat(new HlsPlaylists(hls.plan()).master(folder -> new HlsTrackFiles("codec", List.of())))
                .contains("CHANNELS=\"" + channels + "\"");
    }

    /** The rate counts for what the encoder gets, not for what the film has. */
    @Test
    void raisesALowSampleRateOfStereoThatBecomesMono() {
        AudioStream voice = new AudioStream(1, Optional.of("pcm_s16le"), 32_000, 2, Optional.empty(),
                OptionalLong.empty(), Set.of(), Map.of(), Map.of());
        assertThat(ownArguments(packageOf(Films.video(0, 640, 360), voice).maxAudioChannels(HlsAudioChannels.MONO)))
                .containsSequence("-ar", "48000");
    }

    @Test
    void takesOnlySensibleAudioBitRates() {
        HlsPackage hls = packageOf(Films.video(0, 640, 360));
        assertThatThrownBy(() -> hls.audioKbps(31)).hasMessageContaining("32 to 640 kbit/s, but is 31");
        assertThatThrownBy(() -> hls.audioKbps(641)).hasMessageContaining("32 to 640 kbit/s, but is 641");
        assertThatCode(() -> hls.audioKbps(32).audioKbps(640)).doesNotThrowAnyException();
    }

    /** Once and in the largest size, because it is slow. */
    @Test
    void convertsHdrBeforeItMakesTheSizes() {
        VideoStream hdr = Films.video(0, 3840, 2160, Rotation.NONE, Map.of("color_transfer", "smpte2084"));

        assertThat(ownArguments(packageOf(hdr).sizes(HlsSize.P720, HlsSize.P360)).get(1)).isEqualTo(
                "[0:0]scale=1280:720,setsar=1,zscale=t=linear:p=bt709:npl=203:tin=smpte2084:pin=bt2020:min=bt2020nc,"
                        + "format=gbrpf32le,tonemap=mobius:param=0.5:desat=0:peak=4.926108374384237,"
                        + "sidedata=delete:MASTERING_DISPLAY_METADATA,sidedata=delete:CONTENT_LIGHT_LEVEL,"
                        + "zscale=t=bt709:m=bt709:r=tv:d=ordered,format=yuv420p,split=2[in0][in1];"
                        + "[in0]scale=1280:720,setsar=1[out0];[in1]scale=640:360,setsar=1[out1]");
    }

    @Test
    void takesOnlySensibleSegmentLengths() {
        HlsPackage hls = packageOf(Films.video(0, 640, 360));
        assertThatThrownBy(() -> hls.segmentLength(Duration.ofMillis(999))).hasMessageContaining("1 to 60 seconds");
        assertThatThrownBy(() -> hls.segmentLength(Duration.ofSeconds(61))).hasMessageContaining("1 to 60 seconds");
    }

    private static HlsPackage packageOf(MediaStream... streams) {
        return HlsPackage.of(Input.of(Path.of("a.mkv")), Films.info(streams), Path.of("out"));
    }

    private static HlsPicture picture(HlsSize size, int width, int height) {
        return new HlsPicture(size, new Dimensions(width, height));
    }

    private static VideoStream video(int width, int height) {
        return Films.video(0, width, height);
    }

    private static VideoStream video(int width, int height, Rotation rotation, String pixelShape) {
        return Films.video(0, width, height, rotation, Map.of("sample_aspect_ratio", pixelShape));
    }

    private static AudioStream audio(int index, Map<String, String> tags, Disposition... dispositions) {
        return Films.audio(index, 2, tags, dispositions);
    }
}
