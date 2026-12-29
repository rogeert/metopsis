package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.core.HlsPackage.Settings;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** What can be set on an HLS package. */
class HlsPackageTest {

    private static final AudioStream SOUND = Films.audio(1, 2, Map.of());
    private static final AudioStream OTHER_SOUND = Films.audio(2, 2, Map.of());
    private static final SubtitleStream SUBTITLES = Films.subtitles(3, "ass");
    private static final MediaInfo FILM =
            Films.info(Films.film("h264", "yuv420p", Rotation.NONE, Map.of()), SOUND, OTHER_SOUND, SUBTITLES,
            Films.subtitles(4, "ass"));

    private static final HlsKey KEY = HlsKey.random("/keys/1");

    private static final HlsPackage DEFAULTS = HlsPackage.of(
            Input.of(Path.of("film.mkv")), FILM, Path.of("stream"));

    /** Each method, and what it does to the names and values of the settings. */
    private enum Change {
        SIZES("sizes", Set.of(HlsSize.P240), hls -> hls.sizes(HlsSize.P240)),
        SEGMENT_LENGTH("segmentLength", Duration.ofSeconds(4), hls -> hls.segmentLength(Duration.ofSeconds(4))),
        FORMAT("format", HlsSegmentFormat.MPEG_TS, hls -> hls.segmentFormat(HlsSegmentFormat.MPEG_TS)),
        PRESET("preset", Preset.ULTRAFAST, hls -> hls.preset(Preset.ULTRAFAST)),
        ENCODER("encoder", TestCards.nvidia(VideoCodec.H264),
                hls -> hls.videoEncoder(TestCards.nvidia(VideoCodec.H264))),
        COPIED("copiesVideo", true, HlsPackage::copyVideo),
        NO_VIDEO("leavesOutVideo", true, HlsPackage::withoutVideo),
        AUDIO_TRACKS("audio", Optional.of(List.of(OTHER_SOUND)), hls -> hls.audioTracks(List.of(OTHER_SOUND))),
        SUBTITLE_TRACKS("subtitles", Optional.of(List.of(SUBTITLES)), hls -> hls.subtitleTracks(List.of(SUBTITLES))),
        VIDEO_FOLDERS("videoFolders", new HlsFolderPattern("{quality}"), hls -> hls.videoFolders("{quality}")),
        AUDIO_FOLDERS("audioFolders", new HlsFolderPattern("a{number}"), hls -> hls.audioFolders("a{number}")),
        SUBTITLE_FOLDERS("subtitleFolders", new HlsFolderPattern("s"), hls -> hls.subtitleFolders("s")),
        AUDIO_KBPS("audioKbps", OptionalInt.of(256), hls -> hls.audioKbps(256)),
        CHANNELS("maxAudioChannels", HlsAudioChannels.SURROUND_5_1,
                hls -> hls.maxAudioChannels(HlsAudioChannels.SURROUND_5_1)),
        UNSUPPORTED("skipsUnsupportedSubtitles", true, HlsPackage::withoutUnsupportedSubtitles),
        NAMES("names", new TrackNames(Map.of(1, "it"), Map.of(2, "Comments")),
                hls -> hls.language(SOUND, "it").title(OTHER_SOUND, "Comments")),
        KEY_FOR_PLAYERS("key", Optional.of(KEY), hls -> hls.encryptedWith(KEY)),
        OVERWRITE("existing", HlsPackage.Existing.DELETE, HlsPackage::overwrite),
        DELETE("deletesOnFailure", true, HlsPackage::deleteOutputOnFailure);

        private final String setting;
        private final Object value;
        private final UnaryOperator<HlsPackage> method;

        Change(String setting, Object value, UnaryOperator<HlsPackage> method) {
            this.setting = setting;
            this.value = value;
            this.method = method;
        }
    }

    @Test
    void startsWithTheDefaults() {
        assertThat(DEFAULTS.plan().settings()).isEqualTo(new Settings(
                Set.of(HlsSize.P1080, HlsSize.P720, HlsSize.P480, HlsSize.P360), Duration.ofSeconds(6),
                HlsSegmentFormat.FMP4, Preset.MEDIUM, VideoEncoder.onProcessor(VideoCodec.H264), false, false,
                Optional.empty(),
                Optional.empty(), OptionalInt.empty(), HlsAudioChannels.STEREO, new HlsFolderPattern("video/{quality}"),
                new HlsFolderPattern("audio/{language}"), new HlsFolderPattern("subtitles/{language}"),
                TrackNames.NONE, Optional.empty(), false, HlsPackage.Existing.KEEP, false));
    }

    @ParameterizedTest
    @EnumSource
    void changesOnlyItsOwnSetting(Change change) {
        Settings before = DEFAULTS.plan().settings();

        Settings after = change.method.apply(DEFAULTS).plan().settings();

        assertThat(after).usingRecursiveComparison().ignoringFields(change.setting).isEqualTo(before);
        assertThat(after).extracting(change.setting).isEqualTo(change.value);
        assertThat(DEFAULTS.plan().settings()).isEqualTo(before);
    }

    @Test
    void takesTheFilmFromWhatWasProbed() {
        MediaInfo film = Films.info(Films.video(0, 1920, 1080));

        assertThat(HlsPackage.of(film, Path.of("stream")).plan())
                .usingRecursiveComparison()
                .isEqualTo(HlsPackage.of(Input.of(Films.FILE), film, Path.of("stream")).plan());
    }

    @Test
    void isEqualToAPackageWithTheSameSettings() {
        assertThat(DEFAULTS).isEqualTo(HlsPackage.of(Input.of(Path.of("film.mkv")), FILM, Path.of("stream")))
                .isNotEqualTo(HlsPackage.of(Input.of(Path.of("other.mkv")), FILM, Path.of("stream")))
                .isNotEqualTo(HlsPackage.of(Input.of(Path.of("film.mkv")), FILM, Path.of("other")));
    }

    @ParameterizedTest
    @EnumSource
    void isEqualOnlyWithTheSameChange(Change change) {
        assertThat(change.method.apply(DEFAULTS)).isEqualTo(change.method.apply(DEFAULTS))
                .hasSameHashCodeAs(change.method.apply(DEFAULTS))
                .isNotEqualTo(DEFAULTS);
    }

    @Test
    void tellsItsArgumentsWithoutTouchingTheFolder(@TempDir Path around) {
        Path folder = around.resolve("stream");

        List<String> arguments = HlsPackage.of(Input.of(Path.of("film.mkv")), FILM, folder).arguments();

        assertThat(arguments).contains("-i", "file:film.mkv", "-hls_time")
                .anyMatch(argument -> argument.endsWith("stream/video/1080p/index.m3u8"));
        assertThat(folder).doesNotExist();
    }

    @Test
    void refusesArgumentsForUnsupportedSubtitles() {
        HlsPackage hls = HlsPackage.of(
                Input.of(Path.of("film.mkv")), Films.info(Films.video(0, 640, 360), Films.subtitles(1, "dvd_subtitle")),
                Path.of("stream"));
        assertThatIllegalArgumentException().isThrownBy(hls::arguments)
                .withMessageContaining("withoutUnsupportedSubtitles()");
    }

    @Test
    void refusesATrackOfAnotherFilm() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DEFAULTS.audioTracks(List.of(SOUND, Films.audio(7, 2, Map.of()))))
                .withMessageContaining("Stream 7 isn't an audio track of this film");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DEFAULTS.subtitleTracks(List.of(Films.subtitles(3, "subrip"))))
                .withMessageContaining("Stream 3 isn't a subtitle track of this film");
    }

    @Test
    void refusesATrackTwice() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DEFAULTS.audioTracks(List.of(SOUND, OTHER_SOUND, SOUND)))
                .withMessageContaining("Stream 1 is chosen twice");
    }

    @Test
    void refusesAnEncoderForAnotherCodec() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DEFAULTS.videoEncoder(VideoEncoder.onProcessor(VideoCodec.VP9)))
                .withMessageContaining("H264, H265, AV1, but not VP9");
    }

    /** With every other setting changed before, so that one that falls back to its default is noticed. */
    @ParameterizedTest
    @EnumSource
    void keepsWhatWasSetBefore(Change last) {
        HlsPackage hls = DEFAULTS;
        for (Change change : Change.values()) {
            hls = change == last ? hls : change.method.apply(hls);
        }

        assertThat(last.method.apply(hls).plan().settings()).isEqualTo(new Settings(
                Set.of(HlsSize.P240), Duration.ofSeconds(4), HlsSegmentFormat.MPEG_TS, Preset.ULTRAFAST,
                TestCards.nvidia(VideoCodec.H264), true, true, Optional.of(List.of(OTHER_SOUND)),
                Optional.of(List.of(SUBTITLES)), OptionalInt.of(256), HlsAudioChannels.SURROUND_5_1,
                new HlsFolderPattern("{quality}"), new HlsFolderPattern("a{number}"), new HlsFolderPattern("s"),
                new TrackNames(Map.of(1, "it"), Map.of(2, "Comments")), Optional.of(KEY), true,
                HlsPackage.Existing.DELETE, true));
    }

    @Test
    void refusesNamesThatNoPlayerUnderstands() {
        assertThatIllegalArgumentException().isThrownBy(() -> DEFAULTS.language(SOUND, "Italian!"))
                .withMessageContaining("no language code");
        assertThatIllegalArgumentException().isThrownBy(() -> DEFAULTS.title(SOUND, " "))
                .withMessageContaining("The title");
        assertThatIllegalArgumentException().isThrownBy(() -> DEFAULTS.language(Films.audio(7, 2, Map.of()), "it"))
                .withMessageContaining("Stream 7 isn't an audio track");
    }

    @Test
    void usesTheGivenLanguageAndTitle() {
        HlsPlan plan = DEFAULTS.language(SOUND, "ita").title(SOUND, "Comments").audioTracks(List.of(SOUND)).plan();

        assertThat(plan.audio()).singleElement().satisfies(track -> {
            assertThat(track.folder()).isEqualTo("audio/it");
            assertThat(track.name()).isEqualTo("Comments");
            assertThat(track.language()).contains(new LanguageCode("it"));
        });
    }

    @Test
    void refusesToAddNothing() {
        assertThatIllegalArgumentException()
                .isThrownBy(DEFAULTS.addToExisting().audioTracks(List.of()).subtitleTracks(List.of())::arguments)
                .withMessageContaining("Nothing is left to add");
    }
}
