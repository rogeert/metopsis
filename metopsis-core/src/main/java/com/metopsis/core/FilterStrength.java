package com.metopsis.core;

/** How much a {@link VideoFilter} changes the picture. */
public enum FilterStrength {
    LIGHT(2, "0.5"),
    MEDIUM(4, "1"),
    STRONG(8, "1.5");

    private final int denoising;
    private final String sharpening;

    FilterStrength(int denoising, String sharpening) {
        this.denoising = denoising;
        this.sharpening = sharpening;
    }

    /** For the hqdn3d filter, whose own default is 4. */
    int denoising() {
        return denoising;
    }

    /** For the unsharp filter, whose own default is 1. */
    String sharpening() {
        return sharpening;
    }
}
