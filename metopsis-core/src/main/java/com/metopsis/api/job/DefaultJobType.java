package com.metopsis.api.job;

/**
 * Represents the category of a job, primarily used for routing to the correct execution engine.
 */
public enum DefaultJobType implements JobType {
    /** Job that executes FFmpeg operations. */
    FFMPEG( "FFMPEG" ),
    /** Job that executes FFprobe operations. */
    FFPROBE( "FFPROBE"),
    /** Fallback type when the job category is unknown or cannot be determined. */
    UNKNOWN( "UNKNOWN");

    private final String name;

    DefaultJobType(String name) {
        this.name = name;
    }

    @Override
    public String getName() {
        return name;
    }
}
