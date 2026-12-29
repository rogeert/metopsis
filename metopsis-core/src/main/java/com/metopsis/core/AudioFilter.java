package com.metopsis.core;

import java.time.Duration;

/**
 * A change of the sound, for {@link Output#audioFilter(AudioFilter)}.
 *
 * <pre>{@code
 * Output.of(Path.of("episode.m4a"))
 *         .audioCodec(AudioCodec.AAC)
 *         .audioFilter(AudioFilter.normalizeLoudness())
 *         .audioFilter(AudioFilter.fadeIn(Duration.ofSeconds(2)));
 * }</pre>
 */
public final class AudioFilter {

    private static final double USUAL_LOUDNESS = -16;
    private static final double LOWEST_LOUDNESS = -70;
    private static final double HIGHEST_LOUDNESS = -5;
    private static final double LARGEST_CHANGE = 60;

    /** The filter itself gives 192 kHz. */
    private static final String AFTER_LOUDNESS = ":TP=-1.5:LRA=11,aresample=" + AacSettings.USUAL_SAMPLE_RATE;

    private final String filter;

    private AudioFilter(String filter) {
        this.filter = filter;
    }

    /** As {@link #normalizeLoudness(double)} with -16 LUFS, a common loudness for speech and web video. */
    public static AudioFilter normalizeLoudness() {
        return normalizeLoudness(USUAL_LOUDNESS);
    }

    /**
     * Makes quiet recordings louder and loud ones quieter, so that all are about equally loud. It adapts to the sound
     * as it goes, so it also makes loud and quiet parts more alike. The result has 48 kHz, unless {@link
     * Output#audioSampleRate} says otherwise.
     *
     * @param lufs how loud, from -70 to -5; closer to 0 is louder
     */
    public static AudioFilter normalizeLoudness(double lufs) {
        return new AudioFilter("loudnorm=I="
                + Arguments.requireWithin(LOWEST_LOUDNESS, HIGHEST_LOUDNESS, lufs, "The loudness") + AFTER_LOUDNESS);
    }

    /**
     * Makes the sound louder or quieter by the same amount everywhere.
     *
     * @param decibels from -60 to 60; 6 is about twice the level. Above 0, loud parts can be distorted
     */
    public static AudioFilter volume(double decibels) {
        return new AudioFilter("volume="
                + Arguments.requireWithin(-LARGEST_CHANGE, LARGEST_CHANGE, decibels, "The change of volume") + "dB");
    }

    /** Starts with silence. Put it after {@link #normalizeLoudness()}, which would make the quiet start louder. */
    public static AudioFilter fadeIn(Duration length) {
        return new AudioFilter("afade=in:st=0:d=" + Arguments.positiveSeconds(length, "The length of the fade"));
    }

    /**
     * Gets silent from this time of the result on, and stays so. Put it after {@link #normalizeLoudness()}, which would
     * make the quiet end louder.
     */
    public static AudioFilter fadeOut(Duration start, Duration length) {
        return new AudioFilter("afade=out:st=" + Arguments.fadeStart(start) + ":d="
                + Arguments.positiveSeconds(length, "The length of the fade"));
    }

    /**
     * Any other filter, or several with commas between them, as FFmpeg takes them after {@code -af}.
     *
     * @param filter such as {@code highpass=f=80}
     */
    public static AudioFilter of(String filter) {
        return new AudioFilter(Arguments.requireText(filter, "The filter"));
    }

    /** This filter after others; empty for none. */
    String after(String others) {
        return others.isEmpty() ? filter : others + "," + filter;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AudioFilter audio && filter.equals(audio.filter);
    }

    @Override
    public int hashCode() {
        return filter.hashCode();
    }

    /** As FFmpeg takes it after {@code -af}. */
    @Override
    public String toString() {
        return filter;
    }
}
