package com.metopsis.core;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/** The encoders of NVIDIA's graphics cards. Their settings have other names than those of x264 and x265. */
enum NvidiaEncoder {
    H264(VideoCodec.H264, "h264_nvenc", 23),
    H265(VideoCodec.H265, "hevc_nvenc", 28),
    AV1(VideoCodec.AV1, "av1_nvenc", 35);

    /** On the card, 0 doesn't mean lossless, but that it chooses the quality itself. */
    static final int LOWEST_QUALITY = 1;

    /** FFmpeg 9.1 takes up to 63 for AV1, but 6.1 doesn't. */
    static final int HIGHEST_QUALITY = 51;

    private static final String VARIABLE_BITRATE = "vbr";
    private static final String NO_BITRATE_LIMIT = "0";

    private final VideoCodec codec;
    private final String ffmpegName;
    private final int usualQuality;

    NvidiaEncoder(VideoCodec codec, String ffmpegName, int usualQuality) {
        this.codec = codec;
        this.ffmpegName = ffmpegName;
        this.usualQuality = usualQuality;
    }

    static Optional<NvidiaEncoder> of(VideoCodec codec) {
        return Arrays.stream(values()).filter(encoder -> encoder.codec == codec).findFirst();
    }

    String ffmpegName() {
        return ffmpegName;
    }

    /** The same settings as this encoder calls them. Without a quality or a bitrate, it would make bad files. */
    Map<Flag, String> translated(Map<Flag, String> settings) {
        Map<Flag, String> translated = new EnumMap<>(settings);
        translated.put(Flag.RATE_CONTROL, VARIABLE_BITRATE);
        if (!settings.containsKey(Flag.VIDEO_BITRATE)) {
            translated.remove(Flag.CRF);
            translated.put(Flag.CARD_QUALITY, settings.getOrDefault(Flag.CRF, Integer.toString(usualQuality)));
            translated.put(Flag.VIDEO_BITRATE, NO_BITRATE_LIMIT);
        }
        translated.computeIfPresent(Flag.PRESET, (_, name) -> speedOf(Preset.named(name)));
        return translated;
    }

    private static String speedOf(Preset preset) {
        return switch (preset) {
            case ULTRAFAST, SUPERFAST -> "p1";
            case VERYFAST, FASTER -> "p2";
            case FAST -> "p3";
            case MEDIUM -> "p4";
            case SLOW -> "p5";
            case SLOWER -> "p6";
            case VERYSLOW -> "p7";
        };
    }
}
