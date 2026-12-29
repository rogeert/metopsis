package com.metopsis.core;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * How far a run is.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param time how much of the media has been written. In a command, FFmpeg 7 and 8 give that of the stream that is
 *     furthest behind, such as subtitles with long pauses or sound that ends early
 * @param frame the number of video frames written; empty without video
 * @param fps the frames encoded per second; empty without video
 * @param speed how fast it goes compared to playing the media: 2 is twice as fast; empty while unknown
 * @param sizeBytes the bytes written; empty if the output has no size
 * @param length how much there is to write; empty if the task doesn't know it. {@link HlsPackage} and most of the
 *     {@link Recipes} do, and other commands if they were told with {@link FFmpegCommand#expectedLength}
 */
public record Progress(
        Duration time, OptionalLong frame, OptionalDouble fps, OptionalDouble speed, OptionalLong sizeBytes,
        Optional<Duration> length) {

    private static final double PERCENT = 100;
    private static final double NANOS_IN_SECOND = 1e9;

    /** Checks that nothing is null. */
    public Progress {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(fps, "fps");
        Objects.requireNonNull(speed, "speed");
        Objects.requireNonNull(sizeBytes, "sizeBytes");
        Objects.requireNonNull(length, "length");
    }

    /**
     * The part that is done, from 0 to 100; empty if the {@link #length()} is unknown. This is an estimate: a run often
     * ends just below 100. A package still has some work left at 100, such as its playlists.
     */
    public OptionalDouble percent() {
        return length.isPresent() ? OptionalDouble.of(partOf(length.get())) : OptionalDouble.empty();
    }

    /**
     * How long the run will still take at this speed, in whole seconds. This is an estimate. Empty if the {@link
     * #length()} or the speed is unknown.
     */
    public Optional<Duration> timeLeft() {
        return length.filter(total -> speed.orElse(0) > 0)
                .map(total -> Math.max(0, seconds(total) - seconds(time)) / speed.getAsDouble())
                .map(left -> Duration.ofSeconds((long) Math.ceil(left)));
    }

    /**
     * The part of {@code total} that is done, from 0 to 100. This is an estimate: a finished run often ends just below
     * 100.
     *
     * @param total the length of what is being written; with a start or duration on the input, the length of that part
     * @deprecated {@link #percent()} needs no length here, but one in the task.
     */
    @Deprecated(since = "1.1")
    public double percentOf(Duration total) {
        if (!total.isPositive()) {
            throw new IllegalArgumentException("The total length must be above zero, but is " + total + ".");
        }
        return partOf(total);
    }

    /** Also for a length that is too long for a number of nanoseconds. */
    static double seconds(Duration length) {
        return length.toSeconds() + length.toNanosPart() / NANOS_IN_SECOND;
    }

    private double partOf(Duration total) {
        double part = PERCENT * seconds(time) / seconds(total);
        return Math.min(part, PERCENT);
    }
}
