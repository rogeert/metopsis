package com.metopsis.core;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The codecs that the picture of an HLS package can have. */
enum HlsVideoFormat {
    H264(VideoCodec.H264, 100, Map.of(Flag.SCENE_CUTS, Values.NEVER)),
    /**
     * Otherwise its key frames are open: pictures after them need some before them, and then no segment stands alone.
     * And shortly after a new scene, it wouldn't make another full key frame, so that a segment couldn't end there.
     */
    H265(VideoCodec.H265, 70, Map.of(Flag.X265_SETTINGS, Values.CLOSED_AND_ANYWHERE)),
    AV1(VideoCodec.AV1, 50, Map.of());

    /** Constants of an enum can't use its own fields. */
    private static final class Values {

        static final String NEVER = "0";
        static final String CLOSED_AND_ANYWHERE = "open-gop=0:min-keyint=1";
    }

    private static final int PERCENT = 100;

    private final VideoCodec codec;

    /** How much of the bitrate of H.264 gives about the same picture. */
    private final int bitratePercent;

    private final Map<Flag, String> forSegmentsOnProcessor;

    HlsVideoFormat(VideoCodec codec, int bitratePercent, Map<Flag, String> forSegmentsOnProcessor) {
        this.codec = codec;
        this.bitratePercent = bitratePercent;
        this.forSegmentsOnProcessor = forSegmentsOnProcessor;
    }

    /** @throws IllegalArgumentException if a package can't have this codec */
    static HlsVideoFormat of(VideoCodec codec) {
        return Stream.of(values()).filter(format -> format.codec == codec).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("An HLS package can have "
                        + Stream.of(values()).map(HlsVideoFormat::name).collect(Collectors.joining(", "))
                        + ", but not " + codec + "."));
    }

    VideoCodec codec() {
        return codec;
    }

    /** Old transport streams aren't made for the others: players only take them in fragmented MP4. */
    boolean needsFmp4() {
        return this != H264;
    }

    int maxKbps(HlsSize size) {
        return size.maxKbps() * bitratePercent / PERCENT;
    }

    /** What makes the processor start a segment at each wanted key frame. */
    Map<Flag, String> forSegmentsOnProcessor() {
        return forSegmentsOnProcessor;
    }

    /** An output that encodes the picture for this size. */
    Output encode(Output output, VideoEncoder encoder, Preset preset, HlsSize size) {
        int quality = CardEncoder.usualQuality(codec);
        Output encoded = named(output.videoEncoder(encoder));
        if (codec == VideoCodec.AV1 && !encoder.usesGraphicsCard()) {
            // This encoder only keeps to a limit if it is the bitrate itself.
            return encoded.option(Flag.CRF.text(), String.valueOf(quality))
                    .option(Flag.VIDEO_BITRATE.text(), maxKbps(size) + Arguments.KILOBITS);
        }
        // The presets have no meaning for AV1.
        Output fast = codec == VideoCodec.AV1 ? encoded : encoded.preset(preset);
        return fast.crf(quality).maxVideoKbps(maxKbps(size));
    }

    Output copy(Output output) {
        return named(output.copyVideo());
    }

    private Output named(Output output) {
        return codec == VideoCodec.H265 ? output.option(Flag.VIDEO_TAG.text(), VideoTag.H265) : output;
    }
}
