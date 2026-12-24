package com.metopsis.core;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

/** The encoders of AMD's graphics cards on Windows (AMF). FFmpeg can place key frames with them since 8.0. */
enum AmdWindowsEncoder implements CardEncoder {
    H264(VideoCodec.H264, "h264_amf"),
    H265(VideoCodec.H265, "hevc_amf"),
    AV1(VideoCodec.AV1, "av1_amf");

    private static final String CONSTANT_QUALITY = "cqp";
    private static final String YES = "1";

    private final VideoCodec codec;
    private final String ffmpegName;

    AmdWindowsEncoder(VideoCodec codec, String ffmpegName) {
        this.codec = codec;
        this.ffmpegName = ffmpegName;
    }

    static Optional<AmdWindowsEncoder> of(VideoCodec codec) {
        return Arrays.stream(values()).filter(encoder -> encoder.codec == codec).findFirst();
    }

    @Override
    public String ffmpegName() {
        return ffmpegName;
    }

    @Override
    public Map<Flag, String> translated(Map<Flag, String> settings) {
        Map<Flag, String> translated = CardEncoder.withBitrateForLimit(settings);
        CardEncoder.takeQuality(translated, codec).ifPresent(quality -> {
            String value = Integer.toString(this == AV1 ? quality * AV1_STEPS : quality);
            translated.put(Flag.RATE_CONTROL, CONSTANT_QUALITY);
            translated.put(Flag.QUALITY_OF_KEY_FRAMES, value);
            translated.put(Flag.QUALITY_OF_OTHER_FRAMES, value);
            if (this == H264) {
                translated.put(Flag.QUALITY_BETWEEN_FRAMES, value);
            }
        });
        // Always, so that an FFmpeg that is too old is found out by the trial.
        translated.put(Flag.FULL_KEY_FRAMES_OF_AMD, YES);
        CardEncoder.replacePixelFormat(translated);
        String preset = translated.remove(Flag.PRESET);
        if (preset != null) {
            translated.put(Flag.SPEED_OF_AMD, speedOf(Preset.named(preset)));
        }
        return translated;
    }

    private static String speedOf(Preset preset) {
        return switch (preset) {
            case ULTRAFAST, SUPERFAST, VERYFAST, FASTER -> "speed";
            case FAST, MEDIUM -> "balanced";
            case SLOW, SLOWER, VERYSLOW -> "quality";
        };
    }
}
