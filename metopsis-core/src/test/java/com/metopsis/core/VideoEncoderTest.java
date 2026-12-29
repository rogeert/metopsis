package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** The same settings on the graphics card and on the processor. */
class VideoEncoderTest {

    private static final Output FILE = Output.of(Path.of("out.mp4"));
    private static final VideoEncoder H264 = TestCards.nvidia(VideoCodec.H264);
    private static final VideoEncoder H265 = TestCards.nvidia(VideoCodec.H265);
    private static final VideoEncoder AV1 = TestCards.nvidia(VideoCodec.AV1);

    @Test
    void translatesTheSettingsForTheCard() {
        assertRendered(
                FILE.crf(20).preset(Preset.SLOW).pixelFormat(PixelFormat.YUV420P).videoEncoder(H264),
                "-c:v", "h264_nvenc", "-rc", "vbr", "-cq", "20", "-b:v", "0", "-preset", "p5", "-pix_fmt", "yuv420p");
        assertRendered(
                FILE.videoEncoder(H265).videoKbps(2500),
                "-c:v", "hevc_nvenc", "-tag:v", "hvc1", "-rc", "vbr", "-b:v", "2500k");
    }

    /** FFmpeg would give the card only about 2 Mbit/s. */
    @Test
    void alwaysAsksTheCardForAQuality() {
        assertRendered(FILE.videoEncoder(H264), "-c:v", "h264_nvenc", "-rc", "vbr", "-cq", "23", "-b:v", "0");
        assertRendered(FILE.videoEncoder(H265), "-c:v", "hevc_nvenc", "-tag:v", "hvc1", "-rc", "vbr", "-cq", "28",
                "-b:v", "0");
        assertRendered(FILE.videoEncoder(AV1), "-c:v", "av1_nvenc", "-rc", "vbr", "-cq", "35", "-b:v", "0");
    }

    @ParameterizedTest
    @CsvSource({
        "ULTRAFAST, p1", "SUPERFAST, p1", "VERYFAST, p2", "FASTER, p2", "FAST, p3", "MEDIUM, p4", "SLOW, p5",
        "SLOWER, p6", "VERYSLOW, p7"
    })
    void translatesEveryPreset(Preset preset, String speed) {
        assertThat(FILE.videoEncoder(H264).preset(preset).arguments(1)).containsSequence("-preset", speed);
    }

    @ParameterizedTest
    @EnumSource
    void isTheSameAsTheCodecOnTheProcessor(VideoCodec codec) {
        VideoEncoder processor = VideoEncoder.onProcessor(codec);

        assertThat(FILE.videoEncoder(processor).arguments(1)).isEqualTo(FILE.videoCodec(codec).arguments(1));
        assertThat(processor.usesGraphicsCard()).isFalse();
    }

    @Test
    void checksTheQualityForTheCard() {
        assertThat(FILE.videoEncoder(H264).crf(51).arguments(1)).containsSequence("-cq", "51");
        assertRejected(FILE.videoEncoder(H264).crf(0), "crf for H264 on the graphics card goes from 1 to 51, but is"
                + " 0.");
        assertRejected(FILE.videoEncoder(H265).crf(52), "from 1 to 51");
        assertRejected(FILE.videoEncoder(AV1).crf(52), "from 1 to 51");
        assertRejected(FILE.videoEncoder(H264).crf(20).videoKbps(1000), "not both");
        assertRejected(FILE.videoEncoder(AV1).preset(Preset.FAST), "one of H264, H265, but it is AV1");
    }

    @Test
    void usesTheLastChoice() {
        assertRendered(FILE.videoEncoder(H264).crf(20).videoCodec(VideoCodec.H264), "-c:v", "libx264", "-crf", "20");
        assertRendered(FILE.videoEncoder(H264).copyVideo(), "-c:v", "copy");
        assertRendered(FILE.videoEncoder(H264).videoEncoder("h264_qsv"), "-c:v", "h264_qsv");
    }

    @Test
    void translatesForApple() {
        assertRendered(
                FILE.crf(20).preset(Preset.FAST).pixelFormat(PixelFormat.YUV420P).videoEncoder(
                        TestCards.apple(VideoCodec.H264)),
                "-c:v", "h264_videotoolbox", "-prio_speed", "1", "-g", "250", "-pix_fmt", "nv12", "-q:v", "62");
        assertRendered(
                FILE.videoEncoder(TestCards.apple(VideoCodec.H265)).preset(Preset.SLOW)
                        .pixelFormat(PixelFormat.YUV420P10),
                "-c:v", "hevc_videotoolbox", "-tag:v", "hvc1", "-prio_speed", "0", "-g", "250", "-pix_fmt", "p010le",
                "-q:v", "46");
        assertRendered(
                FILE.videoEncoder(TestCards.apple(VideoCodec.H264)).videoKbps(2500),
                "-c:v", "h264_videotoolbox", "-b:v", "2500k", "-g", "250");
        assertThat(FILE.videoEncoder(TestCards.apple(VideoCodec.H264)).crf(51).arguments(1))
                .containsSequence("-q:v", "1");
    }

    @Test
    void translatesForAmdOnWindows() {
        assertRendered(
                FILE.crf(20).preset(Preset.SLOW).pixelFormat(PixelFormat.YUV420P).videoEncoder(
                        TestCards.amdOnWindows(VideoCodec.H264)),
                "-c:v", "h264_amf", "-rc", "cqp", "-qp_i", "20", "-qp_p", "20", "-qp_b", "20", "-quality", "quality",
                "-forced_idr", "1", "-pix_fmt", "nv12");
        assertRendered(
                FILE.videoEncoder(TestCards.amdOnWindows(VideoCodec.H265)),
                "-c:v", "hevc_amf", "-tag:v", "hvc1", "-rc", "cqp", "-qp_i", "28", "-qp_p", "28", "-forced_idr", "1");
        assertRendered(
                FILE.videoEncoder(TestCards.amdOnWindows(VideoCodec.AV1)).crf(30),
                "-c:v", "av1_amf", "-rc", "cqp", "-qp_i", "120", "-qp_p", "120", "-forced_idr", "1");
        assertRendered(
                FILE.videoEncoder(TestCards.amdOnWindows(VideoCodec.H264)).videoKbps(2500),
                "-c:v", "h264_amf", "-b:v", "2500k", "-forced_idr", "1");
    }

    /** The upload comes last, after the filters of the caller. */
    @Test
    void translatesForAmdOnLinux() {
        assertRendered(
                FILE.crf(20).preset(Preset.SLOW).pixelFormat(PixelFormat.YUV420P).maxPictureSize(1280, 720)
                        .videoFilter(VideoFilter.mirror()).videoEncoder(TestCards.amdOnLinux(VideoCodec.H264)),
                "-c:v", "h264_vaapi", "-rc_mode", "CQP", "-qp", "20", "-vf",
                VideoFilter.maxSize(1280, 720) + "," + VideoFilter.mirror() + ",format=nv12,hwupload");
        assertRendered(
                FILE.videoEncoder(TestCards.amdOnLinux(VideoCodec.H265)),
                "-c:v", "hevc_vaapi", "-tag:v", "hvc1", "-rc_mode", "CQP", "-qp", "28", "-vf",
                "format=nv12|p010le,hwupload");
        assertRendered(
                FILE.videoEncoder(TestCards.amdOnLinux(VideoCodec.AV1)).crf(30).pixelFormat(PixelFormat.P010),
                "-c:v", "av1_vaapi", "-rc_mode", "CQP", "-global_quality:v", "120", "-vf", "format=p010le,hwupload");
        assertRendered(
                FILE.videoEncoder(TestCards.amdOnLinux(VideoCodec.H264)).videoKbps(2500),
                "-c:v", "h264_vaapi", "-b:v", "2500k", "-vf", "format=nv12,hwupload");
    }

    @Test
    void limitsTheBitrate() {
        Output limited = FILE.crf(20).maxVideoKbps(3000);
        assertRendered(
                limited.videoCodec(VideoCodec.H264), "-c:v", "libx264", "-crf", "20", "-maxrate", "3000k", "-bufsize",
                "6000k");
        assertRendered(
                limited.videoEncoder(TestCards.amdOnLinux(VideoCodec.H264)),
                "-c:v", "h264_vaapi", "-b:v", "2000k", "-vf", "format=nv12,hwupload", "-maxrate", "3000k", "-bufsize",
                "6000k");
        assertRendered(
                FILE.videoKbps(1000).maxVideoKbps(3000).videoEncoder(TestCards.amdOnWindows(VideoCodec.H264)),
                "-c:v", "h264_amf", "-b:v", "1000k", "-forced_idr", "1", "-maxrate", "3000k", "-bufsize", "6000k");
        assertRejected(FILE.copyVideo().maxVideoKbps(3000), "maxVideoKbps can't be applied");
        assertThat(FILE.videoEncoder(AV1).maxVideoKbps(3000).arguments(1)).containsSequence("-maxrate", "3000k");
        assertRejected(FILE.videoCodec(VideoCodec.AV1).maxVideoKbps(3000), "for AV1 only on a graphics card");
        for (VideoCodec codec : List.of(
                VideoCodec.VP9, VideoCodec.VP8, VideoCodec.MPEG2, VideoCodec.PRORES)) {
            assertRejected(FILE.videoCodec(codec).maxVideoKbps(3000), "maxVideoKbps needs videoCodec to be one of"
                    + " H264, H265");
        }
    }

    @Test
    void opensTheCardOnceForAllOutputs() {
        Output output = FILE.videoEncoder(TestCards.amdOnLinux(VideoCodec.H264));
        Input film = Input.of(Path.of("film.mkv"));

        assertThat(FFmpegCommand.of(film, output, output, FILE.videoCodec(VideoCodec.H264)).arguments())
                .containsSequence("-n", "-vaapi_device", TestCards.AMD_CARD, "-i")
                .containsOnlyOnce("-vaapi_device");
        VideoEncoder other = VideoEncoder.onGraphicsCard(
                VideoCodec.H264, AmdLinuxEncoder.of(VideoCodec.H264, "/dev/dri/renderD129").orElseThrow());
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FFmpegCommand.of(film, output, FILE.videoEncoder(other)))
                .withMessageContaining("several graphics cards");
    }

    @Test
    void refusesWhatTheOtherCardsCannotDo() {
        for (VideoEncoder card : List.of(
                TestCards.apple(VideoCodec.H265), TestCards.amdOnWindows(VideoCodec.H265),
                TestCards.amdOnLinux(VideoCodec.H265))) {
            assertRejected(FILE.videoEncoder(card).pixelFormat(PixelFormat.YUV444P), "can't encode YUV444P");
            assertRejected(FILE.videoEncoder(card).crf(0), "from 1 to 51");
        }
        for (VideoEncoder card : List.of(
                TestCards.apple(VideoCodec.H264), TestCards.amdOnWindows(VideoCodec.H264),
                TestCards.amdOnLinux(VideoCodec.H264))) {
            assertRejected(FILE.videoEncoder(card).pixelFormat(PixelFormat.YUV420P10), "H264 only with 8 bits");
        }
        assertRejected(
                FILE.videoEncoder(TestCards.amdOnLinux(VideoCodec.H264)).option("-vf", "hflip"),
                "-vf can't be used together with the encoder h264_vaapi, which needs a filter itself");
    }

    @Test
    void isAValueWithFFmpegsName() {
        assertThat(H264).hasToString("h264_nvenc").isEqualTo(TestCards.nvidia(VideoCodec.H264))
                .hasSameHashCodeAs(TestCards.nvidia(VideoCodec.H264))
                .isNotEqualTo(VideoEncoder.onProcessor(VideoCodec.H264)).isNotEqualTo(H265);
        assertThat(H264.usesGraphicsCard()).isTrue();
        assertThat(VideoEncoder.onProcessor(VideoCodec.H264)).hasToString("libx264");
    }

    private static void assertRendered(Output output, String... expected) {
        List<String> arguments = output.arguments(1);
        assertThat(arguments.subList(0, arguments.size() - 1)).containsExactly(expected);
    }

    private static void assertRejected(Output output, String message) {
        assertThatIllegalArgumentException().isThrownBy(() -> output.arguments(1)).withMessageContaining(message);
    }
}
