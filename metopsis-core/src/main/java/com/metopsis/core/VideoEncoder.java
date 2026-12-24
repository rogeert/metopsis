package com.metopsis.core;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What encodes a video: the graphics card or the processor. Get one from {@link
 * FFmpeg#graphicsCardOrProcessor(VideoCodec)} or {@link FFmpeg#graphicsCard(VideoCodec)}, and give it to {@link
 * Output#videoEncoder(VideoEncoder)} or {@link HlsPackage#videoEncoder(VideoEncoder)}.
 *
 * <p>The graphics card is much faster, and leaves the processor free. {@link Output#crf(int)} and {@link
 * Output#preset(Preset)} work with both. The same number gives a similar picture, not the same one, and usually a larger
 * file on the card. An NVIDIA card also keeps to the highest bitrate of the level it picks for the video, so a grainy
 * film can get less quality than asked for.
 *
 * <p>Metopsis uses NVIDIA cards, AMD cards and Apple chips. On an AMD card in Linux, a preset changes nothing, and
 * a filter graph that you write yourself with {@code -filter_complex} doesn't work: use {@link
 * Output#videoFilter(VideoFilter)} instead.
 */
public final class VideoEncoder {

    private static final String NEVER = "0";

    private final VideoCodec codec;
    private final Optional<CardEncoder> card;

    private VideoEncoder(VideoCodec codec, Optional<CardEncoder> card) {
        this.codec = codec;
        this.card = card;
    }

    static VideoEncoder onProcessor(VideoCodec codec) {
        return new VideoEncoder(Objects.requireNonNull(codec, "codec"), Optional.empty());
    }

    static VideoEncoder onGraphicsCard(VideoCodec codec, CardEncoder card) {
        return new VideoEncoder(codec, Optional.of(card));
    }

    /** Whether it is the graphics card, not the processor. */
    public boolean usesGraphicsCard() {
        return card.isPresent();
    }

    VideoCodec codec() {
        return codec;
    }

    int lowestCrf() {
        return usesGraphicsCard() ? CardEncoder.LOWEST_QUALITY : 0;
    }

    int highestCrf() {
        return usesGraphicsCard() ? CardEncoder.HIGHEST_QUALITY : codec.highestCrf();
    }

    /** All settings that this encoder needs, as it calls them. */
    Map<Flag, String> complete(Map<Flag, String> settings) {
        if (card.isPresent()) {
            return card.get().translated(settings);
        }
        return codec.withRequiredSettings(settings);
    }

    /** What it needs so that every wanted key frame can start a segment. */
    Map<Flag, String> forSegments() {
        return card.map(CardEncoder::forSegments).orElse(Map.of(Flag.SCENE_CUTS, NEVER));
    }

    /** The card that FFmpeg must open for the whole command, if this encoder needs that. */
    Optional<String> device() {
        return card.flatMap(CardEncoder::device);
    }

    /** What must be at the end of a filter graph for this encoder, with a comma before it; empty if nothing. */
    String uploadInGraph(PixelFormat format) {
        return card.flatMap(encoder -> encoder.upload(format)).map(filter -> "," + filter).orElse("");
    }

    /** The same encoder behind a filter graph that has {@link #uploadInGraph}. FFmpeg allows no other filter there. */
    VideoEncoder afterGraph() {
        return new VideoEncoder(codec, card.map(CardEncoder::afterUpload));
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof VideoEncoder encoder && codec == encoder.codec && card.equals(encoder.card);
    }

    @Override
    public int hashCode() {
        return Objects.hash(codec, card);
    }

    /** FFmpeg's name for it, such as {@code h264_nvenc} or {@code libx264}. */
    @Override
    public String toString() {
        return card.map(CardEncoder::ffmpegName).orElseGet(codec::encoder);
    }
}
