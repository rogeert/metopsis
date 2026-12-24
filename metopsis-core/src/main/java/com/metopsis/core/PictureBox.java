package com.metopsis.core;

/** The box that a picture must fit in. It is turned for an upright picture, which only FFmpeg knows when it runs. */
record PictureBox(int longSide, int shortSide) {

    /** Encoders refuse much smaller pictures. */
    static final int SMALLEST_SIDE = 16;

    /** In any order. Odd sides become even, because most encoders need that. */
    static PictureBox of(int side, int otherSide) {
        int shortSide = Arguments.requireAtLeast(SMALLEST_SIDE, Math.min(side, otherSide), "Each side of the picture");
        return new PictureBox(even(Math.max(side, otherSide)), even(shortSide));
    }

    private static int even(int side) {
        return side - side % 2;
    }

    /** The picture keeps its shape and is never made larger. Pixels that aren't square become square. */
    String filter() {
        String scale = "min(1,min(" + longSide + "/max(iw*sar,ih)," + shortSide + "/min(iw*sar,ih)))";
        return "scale='" + side("iw*sar", scale) + "':'" + side("ih", scale) + "',setsar=1";
    }

    private static String side(String shown, String scale) {
        return "2*max(1,min(trunc(" + shown + "/2),round(" + shown + "*" + scale + "/2)))";
    }
}
