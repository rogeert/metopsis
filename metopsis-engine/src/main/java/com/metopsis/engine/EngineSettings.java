package com.metopsis.engine;

import java.util.Objects;

/** How an engine works. Start with {@link #defaults()} and change what you need. */
public final class EngineSettings {

    /**
     * Two, because FFmpeg's encoders already use all processor cores, but with only one, a short job would have to wait
     * for a long one.
     */
    private static final int DEFAULT_MAX_RUNNING = 2;

    /** About as many as a person reads in a list. */
    private static final int DEFAULT_KEPT_FINISHED = 100;

    private final int maxRunning;
    private final int keptFinished;

    private EngineSettings(int maxRunning, int keptFinished) {
        if (maxRunning < 1) {
            throw new IllegalArgumentException("At least 1 job must be able to run, but maxRunning is " + maxRunning
                    + ".");
        }
        if (keptFinished < 0) {
            throw new IllegalArgumentException("keptFinished must not be negative, but is " + keptFinished
                    + ". Use 0 to keep no finished jobs.");
        }
        this.maxRunning = maxRunning;
        this.keptFinished = keptFinished;
    }

    /** 2 jobs at once, and 100 finished ones kept. */
    public static EngineSettings defaults() {
        return new EngineSettings(DEFAULT_MAX_RUNNING, DEFAULT_KEPT_FINISHED);
    }

    /**
     * The same settings with another number of jobs at once. On a graphics card, its driver limits how many videos it
     * encodes at once, and every size of an HLS package counts.
     *
     * @throws IllegalArgumentException if it is below 1
     */
    public EngineSettings withMaxRunning(int maxRunning) {
        return new EngineSettings(maxRunning, keptFinished);
    }

    /**
     * The same settings with another number of finished jobs kept.
     *
     * @throws IllegalArgumentException if it is below 0
     */
    public EngineSettings withKeptFinished(int keptFinished) {
        return new EngineSettings(maxRunning, keptFinished);
    }

    /** How many jobs may run at once. */
    public int maxRunning() {
        return maxRunning;
    }

    /** How many finished jobs the engine still lists. */
    public int keptFinished() {
        return keptFinished;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EngineSettings settings && maxRunning == settings.maxRunning
                && keptFinished == settings.keptFinished;
    }

    @Override
    public int hashCode() {
        return Objects.hash(maxRunning, keptFinished);
    }

    @Override
    public String toString() {
        return maxRunning + " jobs at once, " + keptFinished + " finished ones kept";
    }
}
