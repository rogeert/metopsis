package com.metopsis.engine;

/**
 * How an engine works. Start with {@link #defaults()} and change what you need.
 *
 * @param maxRunning how many jobs may run at once, at least 1. On a graphics card, its driver limits how many videos it
 *     encodes at once, and every size of an HLS package counts
 * @param keptFinished how many finished jobs the engine still lists, at least 0
 */
public record EngineSettings(int maxRunning, int keptFinished) {

    /**
     * Two, because FFmpeg's encoders already use all processor cores, but with only one, a short job would have to wait
     * for a long one.
     */
    private static final int DEFAULT_MAX_RUNNING = 2;

    /** About as many as a person reads in a list. */
    private static final int DEFAULT_KEPT_FINISHED = 100;

    /** Checks the limits. */
    public EngineSettings {
        if (maxRunning < 1) {
            throw new IllegalArgumentException("At least 1 job must be able to run, but maxRunning is " + maxRunning
                    + ".");
        }
        if (keptFinished < 0) {
            throw new IllegalArgumentException("keptFinished must not be negative, but is " + keptFinished
                    + ". Use 0 to keep no finished jobs.");
        }
    }

    /** 2 jobs at once, and 100 finished ones kept. */
    public static EngineSettings defaults() {
        return new EngineSettings(DEFAULT_MAX_RUNNING, DEFAULT_KEPT_FINISHED);
    }

    /** The same settings with another number of jobs at once. */
    public EngineSettings withMaxRunning(int maxRunning) {
        return new EngineSettings(maxRunning, keptFinished);
    }

    /** The same settings with another number of finished jobs kept. */
    public EngineSettings withKeptFinished(int keptFinished) {
        return new EngineSettings(maxRunning, keptFinished);
    }
}
