package com.metopsis.cli.service;

import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.core.Progress;
import com.metopsis.engine.JobSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * How far a job has come.
 *
 * @param finishedAt when it ended; for an interrupted job, when that was noticed
 */
record Outcome(
        JobStatus status,
        Optional<Instant> startedAt,
        Optional<Instant> finishedAt,
        Optional<Duration> time,
        Optional<Double> speed,
        Optional<Long> sizeBytes,
        Optional<String> reason,
        List<String> errors) {

    static final Outcome WAITING = without(JobStatus.WAITING, Optional.empty(), Optional.empty(), Optional.empty());

    private static Outcome without(
            JobStatus status, Optional<Instant> startedAt, Optional<Instant> finishedAt, Optional<String> reason) {
        return new Outcome(
                status, startedAt, finishedAt, Optional.empty(), Optional.empty(), Optional.empty(), reason,
                List.of());
    }

    static Outcome started() {
        return without(JobStatus.RUNNING, Optional.of(Instant.now()), Optional.empty(), Optional.empty());
    }

    static Outcome cancelled() {
        return without(JobStatus.CANCELLED, Optional.empty(), Optional.of(Instant.now()), Optional.empty());
    }

    static Outcome failed(String reason) {
        return without(JobStatus.FAILED, Optional.empty(), Optional.of(Instant.now()), Optional.of(reason));
    }

    static Outcome interrupted(Optional<Instant> startedAt) {
        return without(JobStatus.INTERRUPTED, startedAt, Optional.of(Instant.now()), Optional.empty());
    }

    /** @param isStopWanted whether the user stopped the job. When the program is ended, core stops it as well */
    static Outcome of(JobSnapshot job, boolean isStopWanted) {
        JobStatus status = switch (job.state()) {
            case QUEUED -> JobStatus.WAITING;
            case RUNNING -> JobStatus.RUNNING;
            case STOPPING -> JobStatus.STOPPING;
            case COMPLETED -> JobStatus.COMPLETED;
            case STOPPED -> isStopWanted ? JobStatus.STOPPED : JobStatus.INTERRUPTED;
            case ABORTED -> isStopWanted ? JobStatus.ABORTED : JobStatus.INTERRUPTED;
            case CANCELLED -> isStopWanted ? JobStatus.CANCELLED : JobStatus.WAITING;
            case FAILED -> JobStatus.FAILED;
        };
        if (status == JobStatus.WAITING) {
            return WAITING;
        }
        Optional<Progress> progress = job.progress();
        return new Outcome(
                status,
                job.startedAt(),
                job.finishedAt(),
                progress.map(Progress::time),
                progress.map(Progress::speed).filter(OptionalDouble::isPresent).map(OptionalDouble::getAsDouble),
                progress.map(Progress::sizeBytes).filter(OptionalLong::isPresent).map(OptionalLong::getAsLong),
                job.failure().map(failure -> FailureReason.of(failure, job.errors())),
                job.errors());
    }
}
