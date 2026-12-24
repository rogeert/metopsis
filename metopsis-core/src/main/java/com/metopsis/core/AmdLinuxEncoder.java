package com.metopsis.core;

import java.util.Map;
import java.util.Optional;

/**
 * The encoders of AMD's graphics cards on Linux (VA-API). They take only pictures that a filter has uploaded. Presets
 * have no meaning here, because what they would do depends on the driver.
 *
 * @param node the card, such as {@code /dev/dri/renderD128}
 * @param uploads whether the encoder brings the filter for the upload itself
 */
record AmdLinuxEncoder(VideoCodec codec, String node, boolean uploads) implements CardEncoder {

    private static final String CONSTANT_QUALITY = "CQP";
    private static final String UPLOAD = ",hwupload";

    static Optional<AmdLinuxEncoder> of(VideoCodec codec, String node) {
        return nameOf(codec).map(_ -> new AmdLinuxEncoder(codec, node, true));
    }

    private static Optional<String> nameOf(VideoCodec codec) {
        return Optional.ofNullable(switch (codec) {
            case H264 -> "h264_vaapi";
            case H265 -> "hevc_vaapi";
            case AV1 -> "av1_vaapi";
            case VP9, VP8, MPEG2, PRORES -> null;
        });
    }

    @Override
    public String ffmpegName() {
        return nameOf(codec).orElseThrow();
    }

    @Override
    public Map<Flag, String> translated(Map<Flag, String> settings) {
        Map<Flag, String> translated = CardEncoder.withBitrateForLimit(settings);
        CardEncoder.takeQuality(translated, codec).ifPresent(quality -> {
            translated.put(Flag.RATE_CONTROL_OF_VAAPI, CONSTANT_QUALITY);
            if (codec == VideoCodec.AV1) {
                translated.put(Flag.GLOBAL_QUALITY_OF_VAAPI, Integer.toString(quality * AV1_STEPS));
            } else {
                translated.put(Flag.QUALITY_OF_ALL_FRAMES, Integer.toString(quality));
            }
        });
        translated.remove(Flag.PRESET);
        String format = translated.remove(Flag.PIXEL_FORMAT);
        if (uploads) {
            String upload = filter(format == null ? null : PixelFormat.named(format));
            translated.merge(Flag.VIDEO_FILTER, upload, (own, last) -> own + "," + last);
        }
        return translated;
    }

    @Override
    public Optional<String> device() {
        return Optional.of(node);
    }

    @Override
    public Optional<String> upload(PixelFormat format) {
        return Optional.of(filter(format));
    }

    private String filter(PixelFormat format) {
        if (format != null) {
            return "format=" + CardEncoder.layoutOnCard(format, codec).ffmpegName() + UPLOAD;
        }
        // FFmpeg takes the one that is closest to the film. H.264 on a card has only 8 bits.
        String tenBits = codec == VideoCodec.H264 ? "" : "|" + PixelFormat.P010.ffmpegName();
        return "format=" + PixelFormat.NV12.ffmpegName() + tenBits + UPLOAD;
    }

    @Override
    public CardEncoder afterUpload() {
        return new AmdLinuxEncoder(codec, node, false);
    }
}
