package com.metopsis.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Logs what happens to the jobs. A listener like any other, so that a slow log doesn't hold up the engine. */
final class JobLog implements JobListener {

    private static final Logger LOG = LoggerFactory.getLogger(JobLog.class);

    private static final int MILLISECOND_DIGITS = 3;

    /** What was logged last. Most changes are only progress. */
    private record Logged(JobState state, int failedAttempts) {}

    /** The jobs that haven't finished. Only used by the thread of this listener. */
    private final Map<JobId, Logged> logged = new HashMap<>();

    @Override
    public void changed(JobSnapshot job) {
        Logged now = new Logged(job.state(), job.failedAttempts());
        Logged before = job.state().isFinished() ? logged.remove(job.id()) : logged.put(job.id(), now);
        if (!now.equals(before)) {
            log(job);
        }
    }

    private static void log(JobSnapshot job) {
        switch (job.state()) {
            case QUEUED -> job.failure().ifPresentOrElse(
                    failure -> LOG.warn("Attempt {} of job {} ({}) failed. It will be tried again. {}",
                            job.failedAttempts(), job.id(), job.name(), failure.message()),
                    () -> LOG.debug("Job {} ({}) was submitted.", job.id(), job.name()));
            case RUNNING -> LOG.info("Job {} ({}) started, attempt {}.",
                    job.id(), job.name(), job.failedAttempts() + 1);
            case STOPPING -> LOG.debug("Job {} ({}) is being stopped: {}.", job.id(), job.name(), reason(job));
            case COMPLETED -> LOG.info("Job {} ({}) completed after {} s.", job.id(), job.name(), seconds(job));
            case STOPPED -> LOG.info("Job {} ({}) was stopped after {} s: {}.",
                    job.id(), job.name(), seconds(job), reason(job));
            case ABORTED -> LOG.warn("Job {} ({}) was stopped after {} s, and its output may be unusable: {}.",
                    job.id(), job.name(), seconds(job), reason(job));
            case CANCELLED -> LOG.info("Job {} ({}) was cancelled: {}.", job.id(), job.name(), reason(job));
            case FAILED -> LOG.warn("Job {} ({}) failed. {}",
                    job.id(), job.name(), job.failure().orElseThrow().message());
        }
    }

    private static String reason(JobSnapshot job) {
        return switch (job.stopReason().orElseThrow()) {
            case REQUESTED -> "the program asked for it";
            case TIME_LIMIT -> "it reached its time limit";
            case ENGINE_CLOSED -> "the engine was closed";
            case WITHDRAWN -> "its source withdrew it";
            case DEPENDENCY -> job.brokenDependency()
                    .map(needed -> "job " + needed.id() + " (" + needed.name() + ") didn't complete").orElseThrow();
        };
    }

    /** Such as {@code 83.4}. */
    private static String seconds(JobSnapshot job) {
        Duration elapsed = Duration.between(job.startedAt().orElseThrow(), job.finishedAt().orElseThrow());
        return BigDecimal.valueOf(elapsed.toMillis(), MILLISECOND_DIGITS).setScale(1, RoundingMode.HALF_UP)
                .toPlainString();
    }
}
