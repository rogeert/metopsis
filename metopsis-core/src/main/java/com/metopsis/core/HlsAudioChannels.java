package com.metopsis.core;

import java.util.Arrays;

/**
 * For how many speakers the sound of an HLS package is.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum HlsAudioChannels {
    MONO(1),
    STEREO(2),
    /** Six channels: left, right, center, bass and two behind the listener. */
    SURROUND_5_1(6);

    private final int channels;

    HlsAudioChannels(int channels) {
        this.channels = channels;
    }

    int channels() {
        return channels;
    }

    /** The smallest layout with room for all channels of the track, but not more than this one. */
    HlsAudioChannels fitting(AudioStream track) {
        // 0 means that the number is unknown.
        int wanted = track.channels() == 0 ? STEREO.channels : track.channels();
        return Arrays.stream(values())
                .filter(layout -> layout.channels >= wanted || layout == this)
                .findFirst()
                .orElseThrow();
    }
}
