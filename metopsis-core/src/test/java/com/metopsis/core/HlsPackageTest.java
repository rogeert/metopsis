package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.metopsis.core.HlsPackage.Settings;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** What can be set on an HLS package. */
class HlsPackageTest {

    private static final HlsPackage DEFAULTS = HlsPackage.of(
            Path.of("film.mkv"), Films.info(Films.video(0, 1920, 1080)), Path.of("stream"));

    /** Each method, and what it does to the names and values of the settings. */
    private enum Change {
        SIZES("sizes", Set.of(HlsSize.P240), hls -> hls.sizes(HlsSize.P240)),
        SEGMENT_LENGTH("segmentLength", Duration.ofSeconds(4), hls -> hls.segmentLength(Duration.ofSeconds(4))),
        FORMAT("format", HlsSegmentFormat.MPEG_TS, hls -> hls.segmentFormat(HlsSegmentFormat.MPEG_TS)),
        PRESET("preset", Preset.ULTRAFAST, hls -> hls.preset(Preset.ULTRAFAST)),
        ENCODER("encoder", VideoEncoder.onGraphicsCard(VideoCodec.H264),
                hls -> hls.videoEncoder(VideoEncoder.onGraphicsCard(VideoCodec.H264))),
        SUBTITLES("skipsUnsupportedSubtitles", true, HlsPackage::withoutUnsupportedSubtitles),
        OVERWRITE("overwrites", true, HlsPackage::overwrite),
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
                false));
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
                .isEqualTo(HlsPackage.of(Films.FILE, film, Path.of("stream")).plan());
    }

    @Test
    void refusesAnEncoderForAnotherCodec() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> DEFAULTS.videoEncoder(VideoEncoder.onProcessor(VideoCodec.H265)))
                .withMessageContaining("this one is for H265");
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
                VideoEncoder.onGraphicsCard(VideoCodec.H264), true, true, true));
    }
}
