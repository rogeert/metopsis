package com.metopsis.core;

import java.time.Instant;
import java.util.Objects;

/**
 * Which process an FFmpeg is, to recognise it later, even from another program. To stop it, use the run or the job.
 *
 * @param id the ID that the system gave it. The system uses IDs again, so it means nothing without the start
 * @param startedAt when it was started
 */
public record FFmpegProcess(long id, Instant startedAt) {

    /** Checks that nothing is null. */
    public FFmpegProcess {
        Objects.requireNonNull(startedAt, "startedAt");
    }
}
