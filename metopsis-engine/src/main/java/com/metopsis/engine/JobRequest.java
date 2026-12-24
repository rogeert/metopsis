package com.metopsis.engine;

import com.metopsis.core.FFmpegTask;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * A job to submit, with its settings. Only the name and the task are needed.
 *
 * <pre>{@code
 * Job job = engine.submit(JobRequest.of("Holiday film", command)
 *         .withKey(new JobKey("film-7"))
 *         .withPriority(JobPriority.HIGH));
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
    private final Settings settings;

    /** What can be chosen. */
    private record Settings(Optional<JobKey> key, JobPriority priority, Optional<Duration> timeLimit) {

        private static final Settings DEFAULTS = 
                new Settings(Optional.empty(), JobPriority.NORMAL, Optional.empty());
    }

    private JobRequest(String name, Work work, Settings settings) {
        this.name = name;
        this.work = work;
        this.settings = settings;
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
        return new JobRequest(name, work, Settings.DEFAULTS);
    }

    /**
     * Sets your own identity of the job. Another job can have it when this one has ended and its {@link TaskSource} has
     * returned.
     */
    public JobRequest withKey(JobKey key) {
        return with(new Settings(Optional.of(key), settings.priority, settings.timeLimit));
    }

    /** Sets which waiting jobs come first. Without this, it is {@link JobPriority#NORMAL}. */
    public JobRequest withPriority(JobPriority priority) {
        Objects.requireNonNull(priority, "priority");
        return with(new Settings(settings.key, priority, settings.timeLimit));
    }

    /**
     * Stops the job when FFmpeg has run for this long, as {@link Job#stop()} does. The file is then shorter, but
     * playable, so this can also record something for a certain time. Waiting for the turn and a {@link TaskSource}
     * don't count. The job ends with {@link StopReason#TIME_LIMIT}.
     *
     * @throws IllegalArgumentException if the limit isn't above zero
     */
    public JobRequest withTimeLimit(Duration limit) {
        if (!limit.isPositive()) {
            throw new IllegalArgumentException("The time limit must be above zero, but is " + limit + ".");
        }
        return with(new Settings(settings.key, settings.priority, Optional.of(limit)));
    }

    private JobRequest with(Settings changed) {
        return new JobRequest(name, work, changed);
    }

    String name() {
        return name;
    }

    Work work() {
        return work;
    }

    Optional<JobKey> key() {
        return settings.key;
    }

    JobPriority priority() {
        return settings.priority;
    }

    Optional<Duration> timeLimit() {
        return settings.timeLimit;
    }
}
