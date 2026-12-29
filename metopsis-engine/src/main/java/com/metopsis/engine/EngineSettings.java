package com.metopsis.engine;

import java.util.Objects;
import java.util.OptionalInt;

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
    private final OptionalInt maxOnGraphicsCard;
    private final int keptFinished;

    private EngineSettings(int maxRunning, OptionalInt maxOnGraphicsCard, int keptFinished) {
        if (maxRunning < 1) {
            throw new IllegalArgumentException("At least 1 job must be able to run, but maxRunning is " + maxRunning
                    + ".");
        }
        if (maxOnGraphicsCard.isPresent() && maxOnGraphicsCard.getAsInt() < 1) {
            throw new IllegalArgumentException("At least 1 job must be able to run on the graphics card, but"
                    + " maxOnGraphicsCard is " + maxOnGraphicsCard.getAsInt() + ".");
        }
        if (keptFinished < 0) {
            throw new IllegalArgumentException("keptFinished must not be negative, but is " + keptFinished
                    + ". Use 0 to keep no finished jobs.");
        }
        this.maxRunning = maxRunning;
        this.maxOnGraphicsCard = maxOnGraphicsCard;
        this.keptFinished = keptFinished;
    }

    /** 2 jobs at once, and 100 finished ones kept. */
    public static EngineSettings defaults() {
        return new EngineSettings(DEFAULT_MAX_RUNNING, OptionalInt.empty(), DEFAULT_KEPT_FINISHED);
    }

    /**
     * The same settings with another number of jobs at once.
     *
     * @throws IllegalArgumentException if it is below 1
     */
    public EngineSettings withMaxRunning(int maxRunning) {
        return new EngineSettings(maxRunning, maxOnGraphicsCard, keptFinished);
    }

    /**
     * The same settings with a limit of its own for jobs on the graphics card, which are those with {@link
     * JobRequest#withGraphicsCard}. They then don't count against {@link #maxRunning()}, so the card and the processor
     * work side by side. Without this, there is one limit for all.
     *
     * <p>The driver of a card limits how many videos it encodes at once. A package counts as one job here, but encodes
     * one video for each picture size.
     *
     * @throws IllegalArgumentException if it is below 1
     */
    public EngineSettings withMaxOnGraphicsCard(int max) {
        return new EngineSettings(maxRunning, OptionalInt.of(max), keptFinished);
    }

    /**
     * The same settings with another number of finished jobs kept.
     *
     * @throws IllegalArgumentException if it is below 0
     */
    public EngineSettings withKeptFinished(int keptFinished) {
        return new EngineSettings(maxRunning, maxOnGraphicsCard, keptFinished);
    }

    /** How many jobs may run at once. */
    public int maxRunning() {
        return maxRunning;
    }

    /** How many jobs may use the graphics card at once; empty if they have no limit of their own. */
    public OptionalInt maxOnGraphicsCard() {
        return maxOnGraphicsCard;
    }

    /** How many finished jobs the engine still lists. */
    public int keptFinished() {
        return keptFinished;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof EngineSettings settings && maxRunning == settings.maxRunning
                && maxOnGraphicsCard.equals(settings.maxOnGraphicsCard) && keptFinished == settings.keptFinished;
    }

    @Override
    public int hashCode() {
        return Objects.hash(maxRunning, maxOnGraphicsCard, keptFinished);
    }

    @Override
    public String toString() {
        String onCard = maxOnGraphicsCard.isPresent()
                ? maxOnGraphicsCard.getAsInt() + " more on the graphics card, " : "";
        return maxRunning + " jobs at once, " + onCard + keptFinished + " finished ones kept";
    }
}
