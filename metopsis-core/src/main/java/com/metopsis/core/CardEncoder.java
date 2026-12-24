package com.metopsis.core;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

/**
 * An encoder in a graphics card, or in Apple's chips. Callers use the names and numbers of x264 for all of them, and
 * each translates them to its own.
 */
sealed interface CardEncoder permits NvidiaEncoder, AppleEncoder, AmdWindowsEncoder, AmdLinuxEncoder {

    /** On an NVIDIA card, 0 doesn't mean lossless, but that it chooses the quality itself. */
    int LOWEST_QUALITY = 1;

    /** The most that all of them take. */
    int HIGHEST_QUALITY = 51;

    /** AV1 counts from 0 to 255. With this, a number means about the same as for AV1 on the processor. */
    int AV1_STEPS = 4;

    String ffmpegName();

    /** The same settings as this encoder calls them. Without a quality or a bitrate, it would make bad files. */
    Map<Flag, String> translated(Map<Flag, String> settings);

    /** What makes the wanted key frames complete ones, at which a segment can start. */
    default Map<Flag, String> forSegments() {
        return Map.of();
    }

    /** What FFmpeg must open for the whole command; empty if it finds the card itself. */
    default Optional<String> device() {
        return Optional.empty();
    }

    /**
     * The filter that must come last, because this encoder takes only pictures in the memory of the card.
     *
     * @param format null for the one of the film
     */
    default Optional<String> upload(PixelFormat format) {
        return Optional.empty();
    }

    /** The same encoder, for pictures that were uploaded by a filter graph. */
    default CardEncoder afterUpload() {
        return this;
    }

    /** What a file gets if nobody asks for a quality. */
    static int usualQuality(VideoCodec codec) {
        return switch (codec) {
            case H265 -> 28;
            case AV1 -> 35;
            default -> 23;
        };
    }

    /** The settings to begin with, for the encoders that have either a quality or a limit for the bitrate. */
    static Map<Flag, String> withBitrateForLimit(Map<Flag, String> settings) {
        Map<Flag, String> complete = new EnumMap<>(Flag.class);
        complete.putAll(settings);
        String limit = settings.get(Flag.HIGHEST_RATE);
        if (limit != null && !settings.containsKey(Flag.VIDEO_BITRATE)) {
            int kbps = Integer.parseInt(limit.substring(0, limit.length() - Arguments.KILOBITS.length()));
            complete.remove(Flag.CRF);
            complete.put(Flag.VIDEO_BITRATE, kbps * 2 / 3 + Arguments.KILOBITS);
        }
        return complete;
    }

    /** Takes the quality out of the settings; empty if they have a bitrate. */
    static Optional<Integer> takeQuality(Map<Flag, String> settings, VideoCodec codec) {
        String quality = settings.remove(Flag.CRF);
        if (settings.containsKey(Flag.VIDEO_BITRATE)) {
            return Optional.empty();
        }
        return Optional.of(quality == null ? usualQuality(codec) : Integer.parseInt(quality));
    }

    /**
     * How the cards store pixels like these.
     *
     * @throws IllegalArgumentException if they can't, or if they can't encode them with this codec
     */
    static PixelFormat layoutOnCard(PixelFormat format, VideoCodec codec) {
        PixelFormat layout = switch (format) {
            case YUV420P, NV12 -> PixelFormat.NV12;
            case YUV420P10, P010 -> PixelFormat.P010;
            case YUV422P, YUV444P, YUV422P10, YUV444P10 -> throw new IllegalArgumentException("The graphics card can't"
                    + " encode " + format + ". Use YUV420P or YUV420P10, or encode on the processor with"
                    + " videoCodec(...).");
        };
        if (layout == PixelFormat.P010 && codec == VideoCodec.H264) {
            throw new IllegalArgumentException("The graphics card can encode H264 only with 8 bits, not " + format
                    + ". Use YUV420P or H265.");
        }
        return layout;
    }

    /** For the encoders that take pictures from the usual memory. */
    static void replacePixelFormat(Map<Flag, String> settings, VideoCodec codec) {
        settings.computeIfPresent(
                Flag.PIXEL_FORMAT, (_, name) -> layoutOnCard(PixelFormat.named(name), codec).ffmpegName());
    }
}
