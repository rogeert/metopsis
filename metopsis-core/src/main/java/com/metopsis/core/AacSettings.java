package com.metopsis.core;

import java.util.OptionalInt;

/**
 * What AAC needs to sound like the original, and to finish: FFmpeg 9.1 can encode a mono track for ever if it has short
 * sounds between silence, such as a voice, and gets 3900 to 4300 bits for each 1024 samples. That is 192 kbit/s at 48 kHz,
 * but also 128 at 32 kHz and 64 at 16 kHz.
 */
final class AacSettings {

    private static final int MONO = 96;
    private static final int STEREO = 192;
    private static final int SURROUND = 384;

    private static final int STEREO_CHANNELS = 2;

    private static final int USUAL_SAMPLE_RATE = 48_000;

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

    /** The sample rate that a track must get so that FFmpeg finishes it with up to 128 kbit/s; empty to keep its own. */
    static OptionalInt sampleRateFor(AudioStream sound) {
        boolean canBeMono = sound.channels() < STEREO_CHANNELS;
        return canBeMono && sound.sampleRate() < LOWEST_SAFE_SAMPLE_RATE
                ? OptionalInt.of(USUAL_SAMPLE_RATE) : OptionalInt.empty();
    }
}
