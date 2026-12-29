package com.metopsis.core;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/** The encoders of NVIDIA's graphics cards. Their settings have other names than those of x264 and x265. */
enum NvidiaEncoder implements CardEncoder {
    H264(VideoCodec.H264, "h264_nvenc"),
    H265(VideoCodec.H265, "hevc_nvenc"),
    AV1(VideoCodec.AV1, "av1_nvenc");

    private static final String VARIABLE_BITRATE = "vbr";
    private static final String NO_BITRATE_LIMIT = "0";
    private static final String YES = "1";

    private final VideoCodec codec;
    private final String ffmpegName;

    NvidiaEncoder(VideoCodec codec, String ffmpegName) {
        this.codec = codec;
        this.ffmpegName = ffmpegName;
    }

    static Optional<NvidiaEncoder> of(VideoCodec codec) {
        return Arrays.stream(values()).filter(encoder -> encoder.codec == codec).findFirst();
    }

    @Override
    public String ffmpegName() {
        return ffmpegName;
    }

    @Override
    public Map<Flag, String> translated(Map<Flag, String> settings) {
        Map<Flag, String> translated = new EnumMap<>(settings);
        translated.put(Flag.RATE_CONTROL, VARIABLE_BITRATE);
        if (!settings.containsKey(Flag.VIDEO_BITRATE)) {
            translated.remove(Flag.CRF);
            translated.put(Flag.CARD_QUALITY,
                    settings.getOrDefault(Flag.CRF, Integer.toString(CardEncoder.usualQuality(codec))));
            translated.put(Flag.VIDEO_BITRATE, NO_BITRATE_LIMIT);
        }
        translated.computeIfPresent(Flag.PRESET, (_, name) -> speedOf(Preset.named(name)));
        return translated;
    }

    @Override
    public Map<Flag, String> forSegments() {
        return Map.of(Flag.FULL_KEY_FRAMES, YES);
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
