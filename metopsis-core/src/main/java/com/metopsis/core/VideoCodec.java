package com.metopsis.core;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Video codecs that Metopsis can encode with.
 *
 * <p>For any other encoder, use {@link Output#videoEncoder(String)}.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum VideoCodec {
    /** Plays almost everywhere. */
    H264("libx264", "h264", QualityControl.X26X),
    /** Smaller files than H.264, with less support in browsers. */
    H265("libx265", "hevc", QualityControl.X26X),
    /**
     * Small files, slow to encode. Uses {@code libaom-av1} at a usable speed; if your FFmpeg has the faster {@code
     * libsvtav1}, select it with {@link Output#videoEncoder(String)}.
     */
    AV1("libaom-av1", "av1", QualityControl.ZERO_BITRATE),
    /** The usual choice for WebM. */
    VP9("libvpx-vp9", "vp9", QualityControl.ZERO_BITRATE),
    /** For old WebM players. Set its quality with {@link Output#videoKbps(int)}. */
    VP8("libvpx", "vp8", QualityControl.NONE),
    /** For DVDs and broadcasting. Set its quality with {@link Output#videoKbps(int)}. */
    MPEG2("mpeg2video", "mpeg2video", QualityControl.NONE),
    /** Large files for video editing. */
    PRORES("prores_ks", "prores", QualityControl.NONE);

    /** libaom's default speed is far below real time. */
    private static final String LIBAOM_SPEED = "6";

    private static final String NO_BITRATE_LIMIT = "0";

    private final String encoder;
    private final String ffprobeName;
    private final QualityControl qualityControl;

    VideoCodec(String encoder, String ffprobeName, QualityControl qualityControl) {
        this.encoder = encoder;
        this.ffprobeName = ffprobeName;
        this.qualityControl = qualityControl;
    }

    String encoder() {
        return encoder;
    }

    /** What ffprobe calls this codec, which can differ from the encoder. */
    String ffprobeName() {
        return ffprobeName;
    }

    boolean supportsCrf() {
        return qualityControl != QualityControl.NONE;
    }

    int highestCrf() {
        return qualityControl.highestCrf;
    }

    boolean supportsPreset() {
        return qualityControl == QualityControl.X26X;
    }

    /** Whether the encoder really keeps to a highest bitrate. The others exceed it by far, or need an average too. */
    boolean keepsHighestRate() {
        return qualityControl == QualityControl.X26X;
    }

    /** The settings that the caller made, and those that this encoder needs besides. */
    Map<Flag, String> withRequiredSettings(Map<Flag, String> settings) {
        Map<Flag, String> complete = new EnumMap<>(settings);
        if (settings.containsKey(Flag.CRF) && qualityControl == QualityControl.ZERO_BITRATE) {
            complete.put(Flag.VIDEO_BITRATE, NO_BITRATE_LIMIT);
        }
        if (this == AV1) {
            complete.put(Flag.ENCODER_SPEED, LIBAOM_SPEED);
        }
        return complete;
    }

    /** The names of the codecs that match, for error messages. */
    static String namesWhere(Predicate<VideoCodec> condition) {
        return Arrays.stream(values()).filter(condition).map(VideoCodec::name).collect(Collectors.joining(", "));
    }

    private enum QualityControl {
        /** Constant quality and presets, as in x264 and x265. */
        X26X(51),
        /** Constant quality that also needs a bitrate of zero, as in libvpx-vp9 and libaom. */
        ZERO_BITRATE(63),
        /** No constant quality. */
        NONE(0);

        private final int highestCrf;

        QualityControl(int highestCrf) {
            this.highestCrf = highestCrf;
        }
    }
}
