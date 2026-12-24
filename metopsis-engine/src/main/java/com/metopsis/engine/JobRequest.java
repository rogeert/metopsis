package com.metopsis.engine;

import com.metopsis.core.FFmpegTask;
import java.util.Objects;
import java.util.Optional;

/**
 * A job to submit, with its settings. Only the name and the task are needed.
 *
 * <pre>{@code
 * Job job = engine.submit(JobRequest.of("Holiday film", command)
 *         .withKey(new JobKey("film-7")));
 * }</pre>
 *
 * <p>Requests are immutable: every method returns a new one.
 */
public final class JobRequest {

    /** Where the task comes from. */
    sealed interface Work {

        /** It is there already. */
        record Ready(FFmpegTask task) implements Work {}

        /** It is made when the turn comes. */
        record Later(TaskSource source) implements Work {}
    }

    private final String name;
    private final Work work;
    private final Optional<JobKey> key;

    private JobRequest(String name, Work work, Optional<JobKey> key) {
        this.name = name;
        this.work = work;
        this.key = key;
    }

    /**
     * A job with a task that is ready.
     *
     * @param name what to call the job, for people; several jobs can have the same name
     * @param task an {@code FFmpegCommand} or an {@code HlsPackage}. Whether it can work shows only when its turn comes
     * @throws IllegalArgumentException if the name is blank
     */
    public static JobRequest of(String name, FFmpegTask task) {
        return of(name, new Work.Ready(Objects.requireNonNull(task, "task")));
    }

    /**
     * A job with a task that is made when its turn comes.
     *
     * @param name what to call the job, for people; several jobs can have the same name
     * @param source makes the task
     * @throws IllegalArgumentException if the name is blank
     */
    public static JobRequest of(String name, TaskSource source) {
        return of(name, new Work.Later(Objects.requireNonNull(source, "source")));
    }

    private static JobRequest of(String name, Work work) {
        if (name.isBlank()) {
            throw new IllegalArgumentException("A job needs a name that isn't blank, so that people can recognise it.");
        }
        return new JobRequest(name, work, Optional.empty());
    }

    /** Sets your own identity of the job. No two jobs that haven't ended can have the same. */
    public JobRequest withKey(JobKey key) {
        return new JobRequest(name, work, Optional.of(key));
    }

    String name() {
        return name;
    }

    Work work() {
        return work;
    }

    Optional<JobKey> key() {
        return key;
    }
}
