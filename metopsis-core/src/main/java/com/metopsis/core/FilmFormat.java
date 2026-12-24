package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Predicate;

/** The films that {@link Recipes} can make. The ending of the file decides. */
enum FilmFormat {
    MP4(".mp4", true),
    M4V(".m4v", true),
    MOV(".mov", true),
    MKV(".mkv", true),
    /** Can't have H.264. */
    WEBM(".webm", false);

    static final PixelFormat PIXELS = PixelFormat.YUV420P;
    private static final int QUALITY = 18;
    /** FFmpeg takes a format for old iPods otherwise, which can't have H.265. */
    private static final String IPOD_ENDING = ".m4v";

    /** Players of Apple accept H.265 only under this name. */
    private static final String H265_TAG = "hvc1";
    private static final Set<String> WITH_TAG = Set.of(".mp4", IPOD_ENDING, ".mov");

    private static final String EVEN_SIZE = "crop=trunc(iw/2)*2:trunc(ih/2)*2:0:0";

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

    /** An output for this file, which must have one of the endings. */
    static Output into(Path target) {
        Output output = Output.of(target);
        return FileEnding.is(IPOD_ENDING, target) ? output.container(Container.MP4) : output;
    }

    static Output copyPicture(Output output, VideoStream film, Path target) {
        boolean needsTag = film.hasCodec(VideoCodec.H265) && WITH_TAG.stream().anyMatch(e -> FileEnding.is(e, target));
        Output copied = output.copyVideo();
        return needsTag ? copied.option(Flag.VIDEO_TAG.text(), H265_TAG) : copied;
    }

    /**
     * The filters for a part of a film. H.264 can't have an odd width or height, and HDR needs more than 8 bits.
     *
     * @param start where FFmpeg begins to read the film
     */
    static String filtersFor(MediaInfo source, VideoStream film, Duration start) {
        boolean isOdd = film.width() % 2 != 0 || film.height() % 2 != 0;
        return SteadyPicture.filter(source, film, start) + (isOdd ? "," + EVEN_SIZE : "") + HdrFormat.toSdr(film);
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
        return output.videoEncoder(encoder).crf(QUALITY).pixelFormat(PIXELS);
    }

    /** @param tracks in the order of the maps */
    static Output encodeSound(Output output, List<AudioStream> tracks) {
        Output encoded = output.audioCodec(AudioCodec.AAC);
        for (int i = 0; i < tracks.size(); i++) {
            String track = ":" + i;
            encoded = encoded.option(
                    Flag.AUDIO_BITRATE.text() + track, AacSettings.kbpsFor(tracks.get(i).channels()) + Arguments.KILOBITS);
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
        return output.option(Flag.CHAPTERS.text(), Arguments.FROM_NO_INPUT);
    }
}
