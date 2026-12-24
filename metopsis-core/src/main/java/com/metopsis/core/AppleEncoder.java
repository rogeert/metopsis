package com.metopsis.core;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

/** The encoders of Macs with an Apple chip (VideoToolbox). Those with an Intel chip have no constant quality. */
enum AppleEncoder implements CardEncoder {
    H264(VideoCodec.H264, "h264_videotoolbox"),
    H265(VideoCodec.H265, "hevc_videotoolbox");

    /** Apple counts from 1 to 100, and higher is better. */
    private static final int BEST = 102;
    private static final int STEPS = 2;

    /** FFmpeg asks Apple for a key frame every 12 pictures otherwise, which makes files much larger. */
    private static final String KEY_FRAME_DISTANCE = "250";

    private static final String YES = "1";
    private static final String NO = "0";

    private final VideoCodec codec;
    private final String ffmpegName;

    AppleEncoder(VideoCodec codec, String ffmpegName) {
        this.codec = codec;
        this.ffmpegName = ffmpegName;
    }

    static Optional<AppleEncoder> of(VideoCodec codec) {
        return Arrays.stream(values()).filter(encoder -> encoder.codec == codec).findFirst();
    }

    @Override
    public String ffmpegName() {
        return ffmpegName;
    }

    @Override
    public Map<Flag, String> translated(Map<Flag, String> settings) {
        Map<Flag, String> translated = CardEncoder.withBitrateForLimit(settings);
        CardEncoder.takeQuality(translated, codec).ifPresent(quality -> translated.put(
                Flag.PICTURE_QUALITY, Integer.toString(Math.max(1, BEST - STEPS * quality))));
        translated.put(Flag.KEY_FRAME_DISTANCE, KEY_FRAME_DISTANCE);
        CardEncoder.replacePixelFormat(translated, codec);
        String preset = translated.remove(Flag.PRESET);
        if (preset != null) {
            translated.put(Flag.PREFER_SPEED, Preset.named(preset).compareTo(Preset.MEDIUM) < 0 ? YES : NO);
        }
        return translated;
    }
}
