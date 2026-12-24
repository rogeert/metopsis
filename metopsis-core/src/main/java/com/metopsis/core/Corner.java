package com.metopsis.core;

/** Where a logo is in the picture. */
public enum Corner {
    TOP_LEFT(false, false),
    TOP_RIGHT(true, false),
    BOTTOM_LEFT(false, true),
    BOTTOM_RIGHT(true, true);

    private final boolean isRight;
    private final boolean isBottom;

    Corner(boolean isRight, boolean isBottom) {
        this.isRight = isRight;
        this.isBottom = isBottom;
    }

    /** For the overlay filter: W and H are the size of the film, w and h that of the logo. */
    String position(int distance) {
        return "x=" + (isRight ? "W-w-" : "") + distance + ":y=" + (isBottom ? "H-h-" : "") + distance;
    }
}
