package com.metopsis.impl.utils;

/**
 * Utility class containing filename patterns for HLS segment files.
 * The patterns include different zero-padded digit counts.
 */
public class SegmentFilePatterns {
    public static final String FIGURES_1 = "segment_%d";
    public static final String FIGURES_2 = "segment_%02d";
    public static final String FIGURES_3 = "segment_%03d";
    public static final String FIGURES_4 = "segment_%04d";
    public static final String FIGURES_5 = "segment_%05d";

    private SegmentFilePatterns() {}
}
