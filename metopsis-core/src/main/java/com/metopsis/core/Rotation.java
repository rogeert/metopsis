package com.metopsis.core;

/** How a player must turn the stored picture before showing it. */
public enum Rotation {
    /** Not at all. */
    NONE(0),
    /** A quarter turn to the right. */
    CLOCKWISE_90(90),
    /** Upside down. */
    CLOCKWISE_180(180),
    /** A quarter turn to the left. */
    CLOCKWISE_270(270),
    /** By an angle that isn't a quarter turn. */
    OTHER(-1);

    private static final int FULL_TURN = 360;

    private final int clockwiseDegrees;

    Rotation(int clockwiseDegrees) {
        this.clockwiseDegrees = clockwiseDegrees;
    }

    /** FFmpeg counts the other way round: -90 is a quarter turn to the right. */
    static Rotation ofCounterclockwise(int degrees) {
        int clockwise = Math.floorMod(-degrees, FULL_TURN);
        for (Rotation rotation : values()) {
            if (rotation.clockwiseDegrees == clockwise) {
                return rotation;
            }
        }
        return OTHER;
    }
}
