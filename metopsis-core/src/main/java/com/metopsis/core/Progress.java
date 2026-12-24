package com.metopsis.core;

import java.time.Duration;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * How far a run is.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param time how much of the media has been written
 * @param frame the number of video frames written; empty without video
 * @param fps the frames encoded per second; empty without video
 * @param speed how fast it goes compared to playing the media: 2 is twice as fast; empty while unknown
 * @param sizeBytes the bytes written; empty if the output has no size
 */
public record Progress(
        Duration time, OptionalLong frame, OptionalDouble fps, OptionalDouble speed, OptionalLong sizeBytes) {

    private static final double PERCENT = 100;

    /** Checks that nothing is null. */
    public Progress {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(fps, "fps");
        Objects.requireNonNull(speed, "speed");
        Objects.requireNonNull(sizeBytes, "sizeBytes");
    }

    /**
     * The part of {@code total} that is done, from 0 to 100. This is an estimate: a finished run often ends just below
     * 100.
     *
     * @param total the length of what is being written; with a start or duration on the input, the length of that part
     */
    public double percentOf(Duration total) {
        if (!total.isPositive()) {
            throw new IllegalArgumentException("The total length must be above zero, but is " + total + ".");
        }
        double part = PERCENT * time.toNanos() / total.toNanos();
        return Math.min(part, PERCENT);
    }
}
