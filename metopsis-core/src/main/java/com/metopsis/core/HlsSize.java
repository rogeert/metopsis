package com.metopsis.core;

/**
 * The picture sizes of an {@link HlsPackage}.
 *
 * <p>Each is a box that the picture must fit in, turned for an upright picture. The picture keeps its shape: a film of
 * 2.40:1 gets 1920 x 800 in {@link #P1080}. The bitrates are for H.264. H.265 gets 70 percent of them, and AV1 half.
 *
 * <p>A minor version may add constants, so a {@code switch} needs a {@code default}.
 */
public enum HlsSize {
    /** 3840 x 2160, up to 16 Mbit/s. */
    P2160(3840, 2160, 16_000),
    /** 2560 x 1440, up to 9 Mbit/s. */
    P1440(2560, 1440, 9_000),
    /** 1920 x 1080, up to 6 Mbit/s. */
    P1080(1920, 1080, 6_000),
    /** 1280 x 720, up to 3.5 Mbit/s. */
    P720(1280, 720, 3_500),
    /** 854 x 480, up to 1.5 Mbit/s. */
    P480(854, 480, 1_500),
    /** 640 x 360, up to 0.8 Mbit/s. */
    P360(640, 360, 800),
    /** 426 x 240, up to 0.4 Mbit/s. */
    P240(426, 240, 400);

    private final int longSide;
    private final int shortSide;
    private final int maxKbps;

    HlsSize(int longSide, int shortSide, int maxKbps) {
        this.longSide = longSide;
        this.shortSide = shortSide;
        this.maxKbps = maxKbps;
    }

    int longSide() {
        return longSide;
    }

    int shortSide() {
        return shortSide;
    }

    int maxKbps() {
        return maxKbps;
    }
}
