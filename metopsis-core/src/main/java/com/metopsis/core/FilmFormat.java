package com.metopsis.core;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Predicate;

/** The films that {@link Recipes} can make. The ending of the file decides. */
enum FilmFormat {
    MP4(".mp4", true),
    M4V(".m4v", true),
    MOV(".mov", true),
    MKV(".mkv", true),
    /** Can't have H.264. */
    WEBM(".webm", false);

    private static final int QUALITY = 18;
    private static final String NONE = "-1";

    private final String ending;
    private final boolean canHoldH264;

    FilmFormat(String ending, boolean canHoldH264) {
        this.ending = ending;
        this.canHoldH264 = canHoldH264;
    }

    /** @throws IllegalArgumentException if a film with this ending can't be encoded */
    static void checkForEncoding(Path target) {
        check(target, format -> format.canHoldH264);
    }

    /** @throws IllegalArgumentException if no film has this ending */
    static void checkForCopying(Path target) {
        check(target, format -> true);
    }

    private static void check(Path target, Predicate<FilmFormat> isAllowed) {
        List<String> endings = Arrays.stream(values()).filter(isAllowed).map(format -> format.ending).toList();
        if (endings.stream().noneMatch(ending -> FileEnding.is(ending, target))) {
            throw FileEnding.unknown("a film", endings, target);
        }
    }

    /**
     * Encodes the picture in high quality, because the film was encoded before.
     *
     * @throws IllegalArgumentException if the encoder is for another codec
     */
    static Output encodePicture(Output output, VideoEncoder encoder) {
        if (encoder.codec() != VideoCodec.H264) {
            throw new IllegalArgumentException(
                    "A recipe needs an encoder for H264, but this one is for " + encoder.codec() + ".");
        }
        return output.videoEncoder(encoder).crf(QUALITY).pixelFormat(PixelFormat.YUV420P);
    }

    /** @param tracks in the order of the maps */
    static Output encodeSound(Output output, List<AudioStream> tracks) {
        Output encoded = output.audioCodec(AudioCodec.AAC);
        for (int i = 0; i < tracks.size(); i++) {
            String track = ":" + i;
            encoded = encoded.option(
                    Flag.AUDIO_BITRATE.text() + track, AacSettings.kbpsFor(tracks.get(i).channels()) + "k");
            OptionalInt sampleRate = AacSettings.sampleRateFor(tracks.get(i));
            if (sampleRate.isPresent()) {
                encoded = encoded.option(
                        Flag.AUDIO_SAMPLE_RATE.text() + ":a" + track, String.valueOf(sampleRate.getAsInt()));
            }
        }
        return encoded;
    }

    /** They would be at a wrong time. */
    static Output withoutChapters(Output output) {
        return output.option(Flag.CHAPTERS.text(), NONE);
    }
}
