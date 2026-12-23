package com.metopsis.engine;

import com.metopsis.core.Progress;
import com.metopsis.core.RunResult;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Everything about a job at one moment. It never changes; ask the {@link Job} or the engine for a newer one.
 *
 * @param id the number of the job
 * @param name the name it was submitted with
 * @param state where it is
 * @param progress how far FFmpeg is; empty until it reports for the first time
 * @param submittedAt when it was submitted
 * @param startedAt when FFmpeg was started; empty if it wasn't
 * @param finishedAt when it ended; empty until then
 * @param failure why it failed; present exactly when the state is {@link JobState#FAILED}
 * @param errors the last errors that FFmpeg logged, oldest first; empty until the job ends. A completed job can have
 *     some, for example because the input is damaged
 */
public record JobSnapshot(
        JobId id,
        String name,
        JobState state,
        Optional<Progress> progress,
        Instant submittedAt,
        Optional<Instant> startedAt,
        Optional<Instant> finishedAt,
        Optional<JobFailure> failure,
        List<String> errors) {

    /** Copies the errors, and checks that nothing is null and that the values fit the state. */
    public JobSnapshot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(progress, "progress");
        Objects.requireNonNull(submittedAt, "submittedAt");
        errors = List.copyOf(errors);
        requirePresent(state == JobState.FAILED, failure, "failure", state);
        requirePresent(state.isFinished(), finishedAt, "finishedAt", state);
        // A failed job may never have started.
        if (state != JobState.FAILED) {
            requirePresent(state != JobState.QUEUED && state != JobState.CANCELLED, startedAt, "startedAt", state);
        }
    }

    static JobSnapshot queued(JobId id, String name) {
        return new JobSnapshot(
                id,
                name,
                JobState.QUEUED,
                Optional.empty(),
                Instant.now(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
    }

    JobSnapshot running() {
        requireCanBecome(JobState.RUNNING);
        return new JobSnapshot(
                id, name, JobState.RUNNING, progress, submittedAt, now(), finishedAt, failure, errors);
    }

    JobSnapshot stopping() {
        requireCanBecome(JobState.STOPPING);
        return new JobSnapshot(
                id, name, JobState.STOPPING, progress, submittedAt, startedAt, finishedAt, failure, errors);
    }

    JobSnapshot cancelled() {
        requireCanBecome(JobState.CANCELLED);
        return new JobSnapshot(
                id, name, JobState.CANCELLED, progress, submittedAt, startedAt, now(), failure, errors);
    }

    JobSnapshot failed(JobFailure reason, List<String> lastErrors) {
        requireCanBecome(JobState.FAILED);
        return new JobSnapshot(
                id, name, JobState.FAILED, progress, submittedAt, startedAt, now(), Optional.of(reason), lastErrors);
    }

    JobSnapshot ended(RunResult result) {
        JobState end = switch (result.ending()) {
            case COMPLETED -> JobState.COMPLETED;
            case STOPPED -> JobState.STOPPED;
            case ABORTED -> JobState.ABORTED;
        };
        requireCanBecome(end);
        return new JobSnapshot(
                id,
                name,
                end,
                result.lastProgress().or(() -> progress),
                submittedAt,
                startedAt,
                now(),
                failure,
                result.errors());
    }

    JobSnapshot withProgress(Progress latest) {
        return new JobSnapshot(
                id, name, state, Optional.of(latest), submittedAt, startedAt, finishedAt, failure, errors);
    }

    private static Optional<Instant> now() {
        return Optional.of(Instant.now());
    }

    private void requireCanBecome(JobState next) {
        if (!state.canBecome(next)) {
            throw new IllegalStateException("Job " + id + " is " + state + " and can't become " + next + ".");
        }
    }

    private static void requirePresent(boolean expected, Optional<?> value, String name, JobState state) {
        if (value.isPresent() != expected) {
            throw new IllegalArgumentException(
                    "A job that is " + state + " must " + (expected ? "" : "not ") + "have the value " + name + ".");
        }
    }
}
