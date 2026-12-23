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
    private static final VideoEncoder H264 = VideoEncoder.onGraphicsCard(VideoCodec.H264);
    private static final VideoEncoder H265 = VideoEncoder.onGraphicsCard(VideoCodec.H265);
    private static final VideoEncoder AV1 = VideoEncoder.onGraphicsCard(VideoCodec.AV1);

    @Test
    void translatesTheSettingsForTheCard() {
        assertRendered(
                FILE.crf(20).preset(Preset.SLOW).pixelFormat(PixelFormat.YUV420P).videoEncoder(H264),
                "-c:v", "h264_nvenc", "-rc", "vbr", "-cq", "20", "-b:v", "0", "-preset", "p5", "-pix_fmt", "yuv420p");
        assertRendered(
                FILE.videoEncoder(H265).videoKbps(2500),
                "-c:v", "hevc_nvenc", "-rc", "vbr", "-b:v", "2500k");
    }

    /** FFmpeg would give the card only about 2 Mbit/s. */
    @Test
    void alwaysAsksTheCardForAQuality() {
        assertRendered(FILE.videoEncoder(H264), "-c:v", "h264_nvenc", "-rc", "vbr", "-cq", "23", "-b:v", "0");
        assertRendered(FILE.videoEncoder(H265), "-c:v", "hevc_nvenc", "-rc", "vbr", "-cq", "28", "-b:v", "0");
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
        assertRejected(FILE.videoEncoder(H264).crf(0), "crf for H264 on the graphics card goes from 1 to 51, but is 0.");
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
    void refusesCodecsThatNoCardMakes() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> VideoEncoder.onGraphicsCard(VideoCodec.VP9))
                .withMessageContaining("H264, H265, AV1 on the graphics card, but not VP9");
    }

    @Test
    void isAValueWithFFmpegsName() {
        assertThat(H264).hasToString("h264_nvenc").isEqualTo(VideoEncoder.onGraphicsCard(VideoCodec.H264))
                .hasSameHashCodeAs(VideoEncoder.onGraphicsCard(VideoCodec.H264))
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
