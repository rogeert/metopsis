package com.metopsis.engine;

import com.metopsis.core.Progress;
import com.metopsis.core.RunResult;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Everything about a job at one moment. It never changes; ask the {@link Job} or the engine for a newer one. Only the
 * engine can create one, so tests get theirs from an engine or mock it.
 */
public final class JobSnapshot {

    private final JobId id;
    private final String name;
    private final Optional<JobKey> key;
    private final JobState state;
    private final Optional<StopReason> stopReason;
    private final List<JobDependency> dependencies;
    private final int failedAttempts;
    private final Optional<Progress> progress;
    private final Instant submittedAt;
    private final Optional<Instant> startedAt;
    private final Optional<Instant> finishedAt;
    private final Optional<JobFailure> failure;
    private final List<String> errors;

    /** Changes single values by name, so that no change of state has to repeat the others. */
    private static final class Builder {

        private final JobSnapshot before;
        private JobState state;
        private Optional<StopReason> stopReason;
        private List<JobDependency> dependencies;
        private int failedAttempts;
        private Optional<Progress> progress;
        private Optional<Instant> startedAt;
        private Optional<Instant> finishedAt;
        private Optional<JobFailure> failure;
        private List<String> errors;

        Builder(JobSnapshot before) {
            this.before = before;
            state = before.state;
            stopReason = before.stopReason;
            dependencies = before.dependencies;
            failedAttempts = before.failedAttempts;
            progress = before.progress;
            startedAt = before.startedAt;
            finishedAt = before.finishedAt;
            failure = before.failure;
            errors = before.errors;
        }

        JobSnapshot build() {
            return new JobSnapshot(before.id, before.name, before.key, state, stopReason, dependencies,
                    failedAttempts, progress, before.submittedAt, startedAt, finishedAt, failure, errors);
        }
    }

    /** Copies the lists, and checks that nothing is null and that the values fit the state. */
    JobSnapshot(
            JobId id,
            String name,
            Optional<JobKey> key,
            JobState state,
            Optional<StopReason> stopReason,
            List<JobDependency> dependencies,
            int failedAttempts,
            Optional<Progress> progress,
            Instant submittedAt,
            Optional<Instant> startedAt,
            Optional<Instant> finishedAt,
            Optional<JobFailure> failure,
            List<String> errors) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.key = Objects.requireNonNull(key, "key");
        this.state = Objects.requireNonNull(state, "state");
        this.stopReason = Objects.requireNonNull(stopReason, "stopReason");
        this.dependencies = List.copyOf(dependencies);
        this.failedAttempts = failedAttempts;
        this.progress = Objects.requireNonNull(progress, "progress");
        this.submittedAt = Objects.requireNonNull(submittedAt, "submittedAt");
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt");
        this.finishedAt = Objects.requireNonNull(finishedAt, "finishedAt");
        this.failure = Objects.requireNonNull(failure, "failure");
        this.errors = List.copyOf(errors);
        if (stopReason.equals(Optional.of(StopReason.DEPENDENCY))
                && dependencies.stream().noneMatch(JobDependency::isBroken)) {
            throw new IllegalArgumentException("All jobs that this one needs may still complete.");
        }
        if (failedAttempts < 0 || state == JobState.FAILED && failedAttempts == 0) {
            throw new IllegalArgumentException(
                    "A job that is " + state + " can't have " + failedAttempts + " failed attempts.");
        }
        requirePresent(state == JobState.FAILED || state == JobState.QUEUED && failedAttempts > 0, failure, "failure",
                state);
        requirePresent(state.isEarlyEnd(), stopReason, "stopReason", state);
        requirePresent(state.isFinished(), finishedAt, "finishedAt", state);
        // A failed job may never have started.
        if (state != JobState.FAILED) {
            requirePresent(state != JobState.QUEUED && state != JobState.CANCELLED, startedAt, "startedAt", state);
        }
    }

    /** The number of the job. */
    public JobId id() {
        return id;
    }

    /** The name it was submitted with. */
    public String name() {
        return name;
    }

    /** Your own identity of the job; empty if it was submitted without one. */
    public Optional<JobKey> key() {
        return key;
    }

    /** Where it is. */
    public JobState state() {
        return state;
    }

    /**
     * Why it ended early; present exactly when the state is {@link JobState#STOPPING}, {@link JobState#STOPPED},
     * {@link JobState#ABORTED} or {@link JobState#CANCELLED}.
     */
    public Optional<StopReason> stopReason() {
        return stopReason;
    }

    /**
     * The jobs that this one needs, in the order in which they were given. How they ended is only kept up to date until
     * this one starts or ends.
     */
    public List<JobDependency> dependencies() {
        return dependencies;
    }

    /** How many attempts have failed so far, also those whose {@link TaskSource} did. */
    public int failedAttempts() {
        return failedAttempts;
    }

    /** How far FFmpeg is; empty until it reports for the first time. */
    public Optional<Progress> progress() {
        return progress;
    }

    /** When it was submitted. */
    public Instant submittedAt() {
        return submittedAt;
    }

    /** When FFmpeg was started for the current attempt; empty if it wasn't. */
    public Optional<Instant> startedAt() {
        return startedAt;
    }

    /** When it ended; empty until then. */
    public Optional<Instant> finishedAt() {
        return finishedAt;
    }

    /**
     * Why the last attempt failed; present exactly when the state is {@link JobState#FAILED}, or {@link
     * JobState#QUEUED} for another attempt.
     */
    public Optional<JobFailure> failure() {
        return failure;
    }

    /**
     * The last errors that FFmpeg logged, oldest first; empty until the job ends. A completed job can have some, for
     * example because the input is damaged.
     */
    public List<String> errors() {
        return errors;
    }

    /**
     * The job because of which this one was cancelled; present exactly if the reason is {@link StopReason#DEPENDENCY}.
     * If that was cancelled for the same reason, it names the next.
     */
    public Optional<JobDependency> brokenDependency() {
        return stopReason.filter(reason -> reason == StopReason.DEPENDENCY)
                .flatMap(reason -> dependencies.stream().filter(JobDependency::isBroken).findFirst());
    }

    static JobSnapshot queued(JobId id, JobRequest request) {
        return new JobSnapshot(
                id,
                request.name(),
                request.key(),
                JobState.QUEUED,
                Optional.empty(),
                request.dependencies().stream().map(needed -> JobDependency.on(needed.current())).toList(),
                0,
                Optional.empty(),
                Instant.now(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                List.of());
    }

    JobSnapshot running() {
        return become(JobState.RUNNING, next -> {
            next.startedAt = now();
            next.failure = Optional.empty();
        });
    }

    JobSnapshot stopping(StopReason reason) {
        return become(JobState.STOPPING, next -> next.stopReason = Optional.of(reason));
    }

    JobSnapshot cancelled(StopReason reason) {
        return become(JobState.CANCELLED, next -> {
            next.stopReason = Optional.of(reason);
            next.finishedAt = now();
            next.failure = Optional.empty();
        });
    }

    JobSnapshot failed(JobFailure reason, List<String> lastErrors) {
        return become(JobState.FAILED, next -> {
            next.stopReason = Optional.empty();
            next.failedAttempts++;
            next.finishedAt = now();
            next.failure = Optional.of(reason);
            next.errors = lastErrors;
        });
    }

    /** What belonged to the failed attempt is gone, except for the reason. */
    JobSnapshot waitingForAnotherAttempt(JobFailure reason) {
        Consumer<Builder> change = next -> {
            next.failedAttempts++;
            next.progress = Optional.empty();
            next.startedAt = Optional.empty();
            next.failure = Optional.of(reason);
        };
        // It is queued already if its task couldn't be made.
        return state == JobState.QUEUED ? with(change) : become(JobState.QUEUED, change);
    }

    JobSnapshot ended(RunResult result) {
        JobState end = switch (result.ending()) {
            case COMPLETED -> JobState.COMPLETED;
            case STOPPED -> JobState.STOPPED;
            case ABORTED -> JobState.ABORTED;
        };
        return become(end, next -> {
            // If nobody asked the engine, core stopped FFmpeg by itself, because the program is exiting.
            next.stopReason = end.isEarlyEnd() ? stopReason.or(() -> Optional.of(StopReason.ENGINE_CLOSED))
                    : Optional.empty();
            next.progress = result.lastProgress().or(() -> progress);
            next.finishedAt = now();
            next.errors = result.errors();
        });
    }

    /** @param ended one of the jobs that this one needs */
    JobSnapshot withEnded(JobSnapshot ended) {
        return with(next -> next.dependencies = dependencies.stream()
                .map(needed -> needed.id().equals(ended.id()) ? JobDependency.on(ended) : needed)
                .toList());
    }

    JobSnapshot withProgress(Progress latest) {
        return with(next -> next.progress = Optional.of(latest));
    }

    private JobSnapshot become(JobState next, Consumer<Builder> change) {
        if (!state.canBecome(next)) {
            throw new IllegalStateException("Job " + id + " is " + state + " and can't become " + next + ".");
        }
        return with(change.andThen(changed -> changed.state = next));
    }

    private JobSnapshot with(Consumer<Builder> change) {
        Builder changed = new Builder(this);
        change.accept(changed);
        return changed.build();
    }

    private static Optional<Instant> now() {
        return Optional.of(Instant.now());
    }

    private static void requirePresent(boolean expected, Optional<?> value, String name, JobState state) {
        if (value.isPresent() != expected) {
            throw new IllegalArgumentException(
                    "A job that is " + state + " must " + (expected ? "" : "not ") + "have the value " + name + ".");
        }
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof JobSnapshot job && id.equals(job.id) && name.equals(job.name) && key.equals(job.key)
                && state == job.state && stopReason.equals(job.stopReason) && dependencies.equals(job.dependencies)
                && failedAttempts == job.failedAttempts && progress.equals(job.progress)
                && submittedAt.equals(job.submittedAt) && startedAt.equals(job.startedAt)
                && finishedAt.equals(job.finishedAt) && failure.equals(job.failure) && errors.equals(job.errors);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, name, key, state, stopReason, dependencies, failedAttempts, progress, submittedAt,
                startedAt, finishedAt, failure, errors);
    }

    /** For reading only. */
    @Override
    public String toString() {
        return "Job " + id + " \"" + name + "\" is " + state;
    }
}
