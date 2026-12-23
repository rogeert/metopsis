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
 * file on the card. The card also keeps to the highest bitrate of the level it picks for the video, so a grainy film can
 * get less quality than asked for.
 */
public final class VideoEncoder {

    private final VideoCodec codec;
    private final Optional<NvidiaEncoder> card;

    private VideoEncoder(VideoCodec codec, Optional<NvidiaEncoder> card) {
        this.codec = codec;
        this.card = card;
    }

    static VideoEncoder onProcessor(VideoCodec codec) {
        return new VideoEncoder(Objects.requireNonNull(codec, "codec"), Optional.empty());
    }

    /** @throws IllegalArgumentException if no graphics card can encode this */
    static VideoEncoder onGraphicsCard(VideoCodec codec) {
        Optional<NvidiaEncoder> card = NvidiaEncoder.of(codec);
        if (card.isEmpty()) {
            throw new IllegalArgumentException("Metopsis can encode "
                    + VideoCodec.namesWhere(VideoEncoder::isForGraphicsCards) + " on the graphics card, but not " + codec
                    + ". Use videoCodec(...) for it.");
        }
        return new VideoEncoder(codec, card);
    }

    static boolean isForGraphicsCards(VideoCodec codec) {
        return NvidiaEncoder.of(codec).isPresent();
    }

    /** Whether it is the graphics card, not the processor. */
    public boolean usesGraphicsCard() {
        return card.isPresent();
    }

    VideoCodec codec() {
        return codec;
    }

    int lowestCrf() {
        return usesGraphicsCard() ? NvidiaEncoder.LOWEST_QUALITY : 0;
    }

    int highestCrf() {
        return usesGraphicsCard() ? NvidiaEncoder.HIGHEST_QUALITY : codec.highestCrf();
    }

    /** All settings that this encoder needs, as it calls them. */
    Map<Flag, String> complete(Map<Flag, String> settings) {
        if (card.isPresent()) {
            return card.get().translated(settings);
        }
        return codec.withRequiredSettings(settings);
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
        return card.map(NvidiaEncoder::ffmpegName).orElseGet(codec::encoder);
    }
}
