package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Literal arguments on purpose: a test that used our constants would not notice a wrong one. */
class OutputTest {

    private static final int INPUTS = 3;
    private static final Output FILE = Output.of(Path.of("out.mkv"));

    @Test
    void rendersEveryKindOfSettingInAFixedOrder() {
        Output output = Output.of(Path.of("full.mp4"))
                .option("-movflags", "+faststart")
                .duration(Duration.ofMillis(1500))
                .container(Container.MP4)
                .subtitleCodec(SubtitleCodec.MOV_TEXT)
                .audioSampleRate(48_000)
                .audioChannels(2)
                .audioKbps(192)
                .audioCodec(AudioCodec.AAC)
                .pixelFormat(PixelFormat.YUV420P)
                .preset(Preset.SLOW)
                .crf(20)
                .videoCodec(VideoCodec.H264)
                .map(StreamType.VIDEO)
                .map(StreamType.AUDIO)
                .mapIfPresent(StreamType.SUBTITLE);

        assertThat(output.arguments(INPUTS))
                .containsExactly(
                        "-map", "0:v", "-map", "0:a", "-map", "0:s?",
                        "-c:v", "libx264", "-crf", "20", "-preset", "slow", "-pix_fmt", "yuv420p",
                        "-c:a", "aac", "-b:a", "192k", "-ac", "2", "-ar", "48000",
                        "-c:s", "mov_text", "-f", "mp4", "-t", "1.5", "-movflags", "+faststart", "file:full.mp4");
    }

    /** FFmpeg finds the folder of a playlist only with this separator. */
    @Test
    void writesFoldersWithSlashesOnEverySystem() {
        Output output = Output.of(Path.of("films", "full.mp4"));

        assertThat(FFmpegCommand.of(Input.of(Path.of("a.mp4")), output).arguments()).last()
                .isEqualTo("file:films/full.mp4");
    }

    @Test
    void addsWhatAv1Needs() {
        assertRendered(
                FILE.videoCodec(VideoCodec.AV1).crf(30),
                "-c:v", "libaom-av1", "-crf", "30", "-b:v", "0", "-cpu-used", "6");
        assertRendered(
                FILE.videoCodec(VideoCodec.AV1).videoKbps(900),
                "-c:v", "libaom-av1", "-b:v", "900k", "-cpu-used", "6");
        assertRendered(FILE.videoCodec(VideoCodec.AV1), "-c:v", "libaom-av1", "-cpu-used", "6");
    }

    @Test
    void addsWhatVp9Needs() {
        assertRendered(FILE.videoCodec(VideoCodec.VP9).crf(31), "-c:v", "libvpx-vp9", "-crf", "31", "-b:v", "0");
        assertRendered(FILE.videoCodec(VideoCodec.VP9), "-c:v", "libvpx-vp9");
    }

    @Test
    void rendersBitrates() {
        assertRendered(
                FILE.videoCodec(VideoCodec.H264).videoKbps(2500).preset(Preset.FAST),
                "-c:v", "libx264", "-b:v", "2500k", "-preset", "fast");
    }

    @Test
    void rendersCopies() {
        assertRendered(FILE.copyVideo().copyAudio().copySubtitles(), "-c:v", "copy", "-c:a", "copy", "-c:s", "copy");
    }

    @Test
    void rendersEncodersByName() {
        assertRendered(
                FILE.videoEncoder("h264_nvenc").audioEncoder("libfdk_aac"), "-c:v", "h264_nvenc", "-c:a", "libfdk_aac");
    }

    @Test
    void rendersEveryVideoCodec() {
        assertEveryConstant(
                VideoCodec.class,
                Map.of(
                        VideoCodec.H264, "libx264",
                        VideoCodec.H265, "libx265",
                        VideoCodec.AV1, "libaom-av1",
                        VideoCodec.VP9, "libvpx-vp9",
                        VideoCodec.VP8, "libvpx",
                        VideoCodec.MPEG2, "mpeg2video",
                        VideoCodec.PRORES, "prores_ks"),
                "-c:v",
                FILE::videoCodec);
    }

    @Test
    void rendersEveryAudioCodec() {
        assertEveryConstant(
                AudioCodec.class,
                Map.of(
                        AudioCodec.AAC, "aac",
                        AudioCodec.MP3, "libmp3lame",
                        AudioCodec.OPUS, "libopus",
                        AudioCodec.VORBIS, "libvorbis",
                        AudioCodec.FLAC, "flac",
                        AudioCodec.ALAC, "alac",
                        AudioCodec.AC3, "ac3",
                        AudioCodec.EAC3, "eac3"),
                "-c:a",
                FILE::audioCodec);
    }

    @Test
    void rendersEverySubtitleCodecThatCanBeEncoded() {
        assertRendered(FILE.subtitleCodec(SubtitleCodec.SUBRIP), "-c:s", "srt");
        assertRendered(FILE.subtitleCodec(SubtitleCodec.ASS), "-c:s", "ass");
        assertRendered(FILE.subtitleCodec(SubtitleCodec.WEBVTT), "-c:s", "webvtt");
        assertRendered(FILE.subtitleCodec(SubtitleCodec.MOV_TEXT), "-c:s", "mov_text");
    }

    @ParameterizedTest
    @EnumSource(names = {"DVD", "PGS"})
    void rejectsSubtitlesThatCanOnlyBeCopied(SubtitleCodec codec) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FILE.subtitleCodec(codec))
                .withMessageContaining("copySubtitles()");
    }

    @Test
    void rendersEveryContainer() {
        assertEveryConstant(
                Container.class,
                Map.of(
                        Container.MP4, "mp4",
                        Container.MOV, "mov",
                        Container.MATROSKA, "matroska",
                        Container.WEBM, "webm",
                        Container.MPEG_TS, "mpegts",
                        Container.MP3, "mp3",
                        Container.FLAC, "flac",
                        Container.WAV, "wav",
                        Container.OGG, "ogg"),
                "-f",
                FILE::container);
    }

    @Test
    void rendersEveryPixelFormat() {
        assertEveryConstant(
                PixelFormat.class,
                Map.of(
                        PixelFormat.YUV420P, "yuv420p",
                        PixelFormat.YUV422P, "yuv422p",
                        PixelFormat.YUV444P, "yuv444p",
                        PixelFormat.YUV420P10, "yuv420p10le",
                        PixelFormat.YUV422P10, "yuv422p10le",
                        PixelFormat.YUV444P10, "yuv444p10le",
                        PixelFormat.NV12, "nv12",
                        PixelFormat.P010, "p010le"),
                "-pix_fmt",
                FILE::pixelFormat);
    }

    @Test
    void rendersEveryPreset() {
        assertEveryConstant(
                Preset.class,
                Map.of(
                        Preset.ULTRAFAST, "ultrafast",
                        Preset.SUPERFAST, "superfast",
                        Preset.VERYFAST, "veryfast",
                        Preset.FASTER, "faster",
                        Preset.FAST, "fast",
                        Preset.MEDIUM, "medium",
                        Preset.SLOW, "slow",
                        Preset.SLOWER, "slower",
                        Preset.VERYSLOW, "veryslow"),
                "-preset",
                FILE.videoCodec(VideoCodec.H265)::preset);
    }

    @ParameterizedTest
    @ValueSource(strings = {"film.mp4", "film.M4V", "film.mov"})
    void namesH265SoThatPlayersOfAppleAcceptIt(String file) {
        assertThat(Output.of(Path.of(file)).videoCodec(VideoCodec.H265).arguments(1))
                .containsSequence("-tag:v", "hvc1");
    }

    @Test
    void leavesTheNameOfTheCodecAloneElsewhere() {
        Output film = Output.of(Path.of("film.mp4"));

        assertThat(film.videoCodec(VideoCodec.H264).arguments(1)).doesNotContain("-tag:v");
        assertThat(film.videoCodec(VideoCodec.H265).container(Container.MATROSKA).arguments(1))
                .doesNotContain("-tag:v");
        assertThat(film.videoCodec(VideoCodec.H265).option("-tag:v", "hev1").arguments(1))
                .containsOnlyOnce("-tag:v").contains("hev1");
        assertThat(film.videoCodec(VideoCodec.H265).option("-vtag", "hev1").arguments(1)).doesNotContain("-tag:v");
        assertThat(Output.of(Path.of("film")).videoCodec(VideoCodec.H265).container(Container.MP4).arguments(1))
                .contains("-tag:v");
    }

    @Test
    void rendersEveryStreamType() {
        assertEveryConstant(
                StreamType.class,
                Map.of(
                        StreamType.VIDEO, "0:v",
                        StreamType.AUDIO, "0:a",
                        StreamType.SUBTITLE, "0:s",
                        StreamType.DATA, "0:d",
                        StreamType.ATTACHMENT, "0:t"),
                "-map",
                FILE::map);
    }

    @Test
    void keepsMapsInTheOrderOfTheCalls() {
        assertRendered(
                FILE.map(1, StreamType.AUDIO).mapIfPresent(2, StreamType.SUBTITLE).map(StreamType.VIDEO),
                "-map", "1:a", "-map", "2:s?", "-map", "0:v");
    }

    @Test
    void mapsAProbedStreamByItsPosition() {
        MediaStream stream =
                new SubtitleStream(4, Optional.of("subrip"), Set.of(), Map.of("language", "eng"), Map.of());

        assertRendered(FILE.map(stream).map(2, stream), "-map", "0:4", "-map", "2:4");
    }

    @Test
    void rejectsOnlyOptionalMaps() {
        assertRejected(FILE.mapIfPresent(StreamType.SUBTITLE), "mapIfPresent");
    }

    @Test
    void acceptsTheHighestCrfAndRejectsMore() {
        assertRendered(FILE.videoCodec(VideoCodec.H264).crf(51), "-c:v", "libx264", "-crf", "51");
        assertRendered(FILE.videoCodec(VideoCodec.H265).crf(0), "-c:v", "libx265", "-crf", "0");
        assertRejected(FILE.videoCodec(VideoCodec.H264).crf(52), "0 to 51");
        assertRejected(FILE.videoCodec(VideoCodec.H265).crf(52), "0 to 51");
        assertRendered(FILE.videoCodec(VideoCodec.VP9).crf(63), "-c:v", "libvpx-vp9", "-crf", "63", "-b:v", "0");
        assertRejected(FILE.videoCodec(VideoCodec.VP9).crf(64), "0 to 63");
        assertRejected(FILE.videoCodec(VideoCodec.AV1).crf(64), "0 to 63");
    }

    @ParameterizedTest
    @EnumSource(names = {"VP8", "MPEG2", "PRORES"})
    void rejectsCrfForCodecsWithoutIt(VideoCodec codec) {
        assertRejected(FILE.videoCodec(codec).crf(20), "H264, H265, AV1, VP9");
        assertRejected(FILE.crf(20).videoCodec(codec), "H264, H265, AV1, VP9");
    }

    @ParameterizedTest
    @EnumSource(names = {"AV1", "VP9", "VP8", "MPEG2", "PRORES"})
    void rejectsPresetsForCodecsWithoutThem(VideoCodec codec) {
        assertRejected(FILE.videoCodec(codec).preset(Preset.FAST), "one of H264, H265, but it is " + codec);
    }

    @Test
    void rejectsQualitySettingsWithoutAKnownCodec() {
        assertRejected(FILE.crf(20), "not set");
        assertRejected(FILE.preset(Preset.FAST), "not set");
        assertRejected(FILE.videoEncoder("h264_nvenc").crf(20), "h264_nvenc");
        assertRejected(FILE.videoCodec(VideoCodec.H264).crf(20).videoEncoder("h264_nvenc"), "h264_nvenc");
    }

    @Test
    void rejectsQualityTogetherWithBitrate() {
        assertRejected(FILE.videoCodec(VideoCodec.H264).crf(20).videoKbps(1000), "not both");
        assertRejected(FILE.videoCodec(VideoCodec.VP9).videoKbps(1000).crf(20), "not both");
    }

    @Test
    void rejectsEncodingSettingsForCopiedStreams() {
        assertRejected(FILE.copyVideo().crf(20), "copied");
        assertRejected(FILE.videoCodec(VideoCodec.H264).crf(20).copyVideo(), "so crf can't");
        assertRejected(FILE.copyVideo().preset(Preset.FAST), "so preset can't");
        assertRejected(FILE.copyVideo().videoKbps(1000), "so videoKbps can't");
        assertRejected(FILE.copyVideo().pixelFormat(PixelFormat.NV12), "so pixelFormat can't");
        assertRejected(FILE.copyAudio().audioKbps(96), "so audioKbps can't");
        assertRejected(FILE.audioChannels(2).copyAudio(), "so audioChannels can't");
        assertRejected(FILE.copyAudio().audioSampleRate(48_000), "so audioSampleRate can't");
    }

    @Test
    void writesTheLargestPictureSizeAsAFilter() {
        String scale = "min(1,min(1280/max(iw*sar,ih),720/min(iw*sar,ih)))";
        String filter = "scale='2*max(1,min(trunc(iw*sar/2),round(iw*sar*" + scale + "/2)))'"
                + ":'2*max(1,min(trunc(ih/2),round(ih*" + scale + "/2)))',setsar=1";
        assertRendered(FILE.maxPictureSize(1280, 720), "-vf", filter);
        assertRendered(FILE.maxPictureSize(721, 1281), "-vf", filter);
    }

    @Test
    void keepsTheOrderOfTheFilters() {
        assertRendered(FILE.videoFilter(VideoFilter.mirror()).videoFilter(VideoFilter.stretch(640, 360))
                .videoFilter(VideoFilter.of("vignette")), "-vf", "hflip,scale=640:360,setsar=1,vignette");
    }

    @Test
    void refusesABoxBelow16() {
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.maxPictureSize(1280, 15));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.maxPictureSize(15, 1280));
        assertThat(FILE.maxPictureSize(16, 16)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-vf", "-s", "-filter:v", "-filter", "-s:v:0", "-filter:v:0", "-/filter:v"})
    void refusesASizeBesideAnotherVideoFilter(String option) {
        assertRejected(FILE.maxPictureSize(1280, 720).option(option, "x"), option + " can't be used together with"
                + " videoFilter");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-af", "-filter:a", "-sn", "-filter_threads"})
    void allowsASizeBesideOtherOptions(String option) {
        assertThat(FILE.maxPictureSize(1280, 720).option(option, "x").arguments(INPUTS)).contains("-vf", option);
    }

    @Test
    void refusesSizeAndFrameRateOfACopiedVideo() {
        assertRejected(FILE.copyVideo().maxPictureSize(1280, 720), "so videoFilter or maxPictureSize can't");
        assertRejected(FILE.copyVideo().frameRate(25), "so frameRate can't");
    }

    @Test
    void writesTheFrameRateInFull() {
        assertRendered(FILE.frameRate(25), "-r", "25");
        assertRendered(FILE.frameRate(100), "-r", "100");
        assertRendered(FILE.frameRate(30000 / 1001.0), "-r", "29.97002997002997");
        assertRendered(FILE.frameRate(0.0001), "-r", "0.0001");
    }

    @ParameterizedTest
    @ValueSource(doubles = {0, -1, 1000.5, Double.NaN, Double.POSITIVE_INFINITY})
    void refusesImpossibleFrameRates(double rate) {
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.frameRate(rate));
    }

    @ParameterizedTest
    @EnumSource(names = {"FLAC", "ALAC"})
    void rejectsBitratesForLosslessAudio(AudioCodec codec) {
        assertRejected(FILE.audioCodec(codec).audioKbps(192), "lossless");
    }

    @Test
    void replacesAnEarlierCodecChoice() {
        assertRendered(FILE.copyVideo().videoCodec(VideoCodec.H264).crf(20), "-c:v", "libx264", "-crf", "20");
        assertRendered(
                FILE.audioCodec(AudioCodec.FLAC).audioCodec(AudioCodec.MP3).audioKbps(96),
                "-c:a", "libmp3lame", "-b:a", "96k");
        assertRendered(
                FILE.audioCodec(AudioCodec.FLAC).audioEncoder("wmav2").audioKbps(96),
                "-c:a", "wmav2", "-b:a", "96k");
    }

    @Test
    void rejectsNumbersThatAreTooLowAtOnce() {
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.crf(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.videoKbps(0));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.audioKbps(0));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.audioChannels(0));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.audioSampleRate(0));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.map(-1, StreamType.VIDEO));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.duration(Duration.ZERO));
    }

    @Test
    void allowsTheDashForAnOutputThatWritesNothing() {
        assertThat(Output.of("-").option("-f", "null").option("-an").arguments(INPUTS))
                .containsExactly("-f", "null", "-an", "-");
        assertRejected(Output.of("-").option("-f", "mp4"), "stdin, stdout and stderr");
        assertRejected(Output.of("pipe:1").option("-f", "null"), "stdin, stdout and stderr");
        assertRejected(Output.of("-").option("-an").option("-f"), "stdin, stdout and stderr");
    }

    @Test
    void letsTheLastFormatDecideWhetherAnythingIsWritten() {
        assertRejected(Output.of("-").option("-f", "null").option("-f", "matroska"), "stdin, stdout and stderr");
        assertThat(Output.of("-").option("-f", "matroska").option("-f", "null").arguments(INPUTS))
                .endsWith("null", "-");
    }

    @Test
    void rejectsMapsFromInputsThatDoNotExist() {
        assertRejected(FILE.map(1, StreamType.AUDIO), "from input 1, but the last input is 0");
        assertRejected(FILE.map(StreamType.VIDEO).mapIfPresent(5, StreamType.AUDIO), "from input 5");
        List<Input> two = List.of(Input.of("a.mkv"), Input.of("b.mkv"));
        assertThat(FFmpegCommand.of(two, List.of(FILE.map(1, StreamType.AUDIO))).arguments()).contains("1:a");
    }

    @Test
    void rejectsMissingNames() {
        assertThatIllegalArgumentException().isThrownBy(() -> Output.of(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> Output.of(Path.of("")));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.videoEncoder(""));
        assertThatIllegalArgumentException().isThrownBy(() -> FILE.audioEncoder(" "));
    }

    @Test
    void rejectsTextThatFFmpegWouldReadAsAnOption() {
        assertRejected(Output.of("-out.mkv"), "Output.of(Path)");
        assertThat(Output.of(Path.of("-out.mkv")).arguments(INPUTS)).containsExactly("file:-out.mkv");
    }

    @Test
    void isEqualToAnOutputWithTheSameSettings() {
        Supplier<Output> output = () -> Output.of("a.mp4").map(0, StreamType.VIDEO).videoCodec(VideoCodec.H264)
                .audioCodec(AudioCodec.AAC).crf(20).option("-shortest");

        assertThat(output.get()).isEqualTo(output.get()).hasSameHashCodeAs(output.get())
                .isNotEqualTo(output.get().crf(21))
                .isNotEqualTo(output.get().copyAudio())
                .isNotEqualTo(output.get().option("-shortest"));
        assertThat(Output.of("a.mp4")).isNotEqualTo(Output.of("b.mp4"));
    }

    @Test
    void isNotChangedByItsOwnMethods() {
        FILE.videoCodec(VideoCodec.H264).crf(1).map(StreamType.VIDEO).option("-an");

        assertThat(FILE.arguments(INPUTS)).containsExactly("file:out.mkv");
    }

    private static void assertRendered(Output output, String... expected) {
        assertThat(output.arguments(INPUTS).subList(0, output.arguments(INPUTS).size() - 1)).containsExactly(expected);
    }

    private static void assertRejected(Output output, String messagePart) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FFmpegCommand.of(Input.of("in.mkv"), output))
                .withMessageContaining(messagePart);
    }

    /** Fails if a constant is added without its expected text. */
    private static <E extends Enum<E>> void assertEveryConstant(
            Class<E> type, Map<E, String> expected, String flag, Function<E, Output> setting) {
        assertThat(expected).containsOnlyKeys(type.getEnumConstants());
        expected.forEach((constant, text) -> assertThat(setting.apply(constant).arguments(INPUTS))
                .as(constant.name())
                .containsSubsequence(flag, text));
    }
}
