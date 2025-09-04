package com.metopsis.api.job;

/**
 * Standardized priority levels for jobs, ordered from LOW (least urgent) to CRITICAL (most urgent).
 * These values are used to influence scheduling and execution order within job queues.
 */
public enum JobLevelPriority implements JobPriority {

    /** Lowest priority, suitable for background or non-urgent processing. */
    LOW(1),
    /** Normal priority for routine tasks. */
    MEDIUM(2),
    /** Elevated priority requiring faster processing. */
    HIGH(3),
    /** Time-sensitive tasks that should be prioritized over most others. */
    URGENT(4),
    /** Highest priority, critical operations that should be executed as soon as possible. */
    CRITICAL(5);

    private final int value;

    JobLevelPriority(final int value) {
        this.value = value;
    }

    /**
     * Returns the scalar value representing the priority level.
     *
     * @return integer value used for ordering
     */
    @Override
    public int getValue() {
        return value;
    }
}
