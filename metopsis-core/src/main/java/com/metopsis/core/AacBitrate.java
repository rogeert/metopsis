package com.metopsis.core;

/** How much AAC needs to sound like the original. */
final class AacBitrate {

    /**
     * Not more: FFmpeg 9.1 never finishes a mono track with 192 kbit/s if it has short sounds between silence, as in a
     * recording of a voice. With 160 it does.
     */
    private static final int MONO = 96;
    private static final int STEREO = 192;
    private static final int SURROUND = 384;

    private static final int STEREO_CHANNELS = 2;

    private AacBitrate() {}

    /**
     * In kilobits per second.
     *
     * @param channels 0 if unknown, which could be mono
     */
    static int of(int channels) {
        if (channels > STEREO_CHANNELS) {
            return SURROUND;
        }
        return channels == STEREO_CHANNELS ? STEREO : MONO;
    }
}
