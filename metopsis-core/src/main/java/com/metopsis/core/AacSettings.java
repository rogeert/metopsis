package com.metopsis.core;

import java.util.OptionalInt;

/**
 * What AAC needs to sound like the original, and to finish: FFmpeg 9.1 can encode a mono track for ever if it has short
 * sounds between silence, such as a voice, and gets 3900 to 4300 bits for each 1024 samples. That is 192 kbit/s at 48
 * kHz, but also 128 at 32 kHz and 64 at 16 kHz. Stereo and 5.1 finished at every rate that was tried, from 64 to 768.
 */
final class AacSettings {

    private static final int MONO = 96;
    private static final int STEREO = 192;
    private static final int SURROUND = 384;

    static final int STEREO_CHANNELS = 2;

    /** In kilobits per second, at 44.1 kHz or more. */
    static final int HIGHEST_SAFE_MONO = 128;

    static final int USUAL_SAMPLE_RATE = 48_000;

    /** From here on, 128 kbit/s are few enough for mono. */
    private static final int LOWEST_SAFE_SAMPLE_RATE = 44_100;

    private AacSettings() {}

    /**
     * In kilobits per second.
     *
     * @param channels 0 if unknown, which could be mono
     */
    static int kbpsFor(int channels) {
        if (channels > STEREO_CHANNELS) {
            return SURROUND;
        }
        return channels == STEREO_CHANNELS ? STEREO : MONO;
    }

    /**
     * The sample rate that a track must get so that FFmpeg finishes it with up to 128 kbit/s; empty to keep its own.
     */
    static OptionalInt sampleRateFor(AudioStream sound) {
        return sampleRateFor(sound.channels(), sound.sampleRate());
    }

    /** @param channels how many the encoder gets; 0 if unknown, which could be mono */
    static OptionalInt sampleRateFor(int channels, int sampleRate) {
        return channels < STEREO_CHANNELS && sampleRate < LOWEST_SAFE_SAMPLE_RATE
                ? OptionalInt.of(USUAL_SAMPLE_RATE) : OptionalInt.empty();
    }
}
