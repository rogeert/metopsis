package com.metopsis.engine;

import com.metopsis.core.FFmpegTask;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A job to submit, with its settings. Only the name and the task are needed.
 *
 * <pre>{@code
 * Job job = engine.submit(JobRequest.of("Holiday film", command)
 *         .withKey(new JobKey("film-7"))
 *         .withPriority(JobPriority.HIGH)
 *         .withRetries(3, Duration.ofMinutes(1)));
 * }</pre>
 *
 * <p>Requests are immutable: every method returns a new one. Two requests are never equal, because a {@link TaskSource}
 * can't be compared.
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
    private record Settings(
            Optional<JobKey> key, JobPriority priority, Retries retries, Optional<Duration> timeLimit,
            List<Job> dependencies, boolean usesGraphicsCard) {

        private static final Settings DEFAULTS = new Settings(
                Optional.empty(), JobPriority.NORMAL, new Retries(0, Duration.ZERO), Optional.empty(), List.of(),
                false);
    }

    /**
     * What happens after a failed attempt.
     *
     * @param count how many more there can be
     * @param pause how long to wait before each
     */
    record Retries(int count, Duration pause) {}

    private JobRequest(String name, Work work, Settings settings) {
        this.name = name;
        this.work = work;
        this.settings = settings;
    }

    /**
     * A job with a task that is ready.
     *
     * @param name what to call the job, for people; several jobs can have the same name
     * @param task such as an {@code FFmpegCommand} or an {@code HlsPackage}. Whether it can work shows only when its
     *     turn comes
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
        return with(new Settings(
                Optional.of(key), settings.priority, settings.retries, settings.timeLimit, settings.dependencies,
                settings.usesGraphicsCard));
    }

    /** Sets which waiting jobs come first. Without this, it is {@link JobPriority#NORMAL}. */
    public JobRequest withPriority(JobPriority priority) {
        Objects.requireNonNull(priority, "priority");
        return with(new Settings(
                settings.key, priority, settings.retries, settings.timeLimit, settings.dependencies,
                settings.usesGraphicsCard));
    }

    /**
     * Tries the job again if FFmpeg fails, or if its {@link TaskSource} throws an exception. During the pause, the job
     * is {@link JobState#QUEUED} and others have its turn. A source is asked again for each attempt.
     *
     * <p>Before another attempt, the files that the failed one has begun are deleted, as
     * {@link FFmpegTask#deleteOutputOnFailure()} describes. If one stays, or a file of somebody else is there by then,
     * the job fails and replaces nothing.
     *
     * <p>A job isn't tried again if FFmpeg couldn't be started, if it was stopped or reached its time limit, or if
     * somebody else stopped FFmpeg with a signal. FFmpeg itself takes a connection that breaks for the
     * end of the film: add {@code .option("-xerror")} to the command to make that a failure.
     *
     * @param retries how many more attempts there can be after the first
     * @param pause how long to wait before each
     * @throws IllegalArgumentException if one of them is negative
     */
    public JobRequest withRetries(int retries, Duration pause) {
        if (retries < 0 || pause.isNegative()) {
            throw new IllegalArgumentException("Neither the retries nor the pause can be negative, but they are "
                    + retries + " and " + pause + ".");
        }
        return with(new Settings(settings.key, settings.priority, new Retries(retries, pause), settings.timeLimit,
                settings.dependencies, settings.usesGraphicsCard));
    }

    /**
     * Stops the job when FFmpeg has run for this long, as {@link Job#stop()} does. The file is then shorter, but
     * normally playable, so this can also record something for a certain time. Waiting for the turn and a
     * {@link TaskSource} don't count. A job that is stopped so isn't tried again. It ends with
     * {@link StopReason#TIME_LIMIT}.
     *
     * @throws IllegalArgumentException if the limit isn't above zero
     */
    public JobRequest withTimeLimit(Duration limit) {
        if (!limit.isPositive()) {
            throw new IllegalArgumentException("The time limit must be above zero, but is " + limit + ".");
        }
        return with(new Settings(
                settings.key, settings.priority, settings.retries, Optional.of(limit), settings.dependencies,
                settings.usesGraphicsCard));
    }

    /** As {@link #withDependencies(Collection)}. */
    public JobRequest withDependencies(Job... jobs) {
        return withDependencies(List.of(jobs));
    }

    /**
     * Lets the job wait until all of these have completed. Until then it is {@link JobState#QUEUED}. A
     * {@link TaskSource} is only called after that, so it can look at what they made.
     *
     * <p>If one of them ends in another way, this job is {@link JobState#CANCELLED} with
     * {@link StopReason#DEPENDENCY}. That includes one that was stopped by its time limit: to record for a certain time
     * and go on, use {@code Output.duration} instead. A pause between two attempts isn't an end.
     *
     * <p>A second call replaces the first. The priority of this job isn't passed on to the others.
     *
     * @param jobs jobs of the same engine; they may have ended already
     */
    public JobRequest withDependencies(Collection<Job> jobs) {
        List<Job> each = List.copyOf(new LinkedHashSet<>(jobs));
        return with(new Settings(settings.key, settings.priority, settings.retries, settings.timeLimit, each,
                settings.usesGraphicsCard));
    }

    /**
     * Says whether the job uses the graphics card, for {@link EngineSettings#withMaxOnGraphicsCard}. The engine can't
     * see that by itself. Without this, it doesn't.
     *
     * <pre>{@code
     * VideoEncoder encoder = ffmpeg.graphicsCardOrProcessor(VideoCodec.H264);
     * JobRequest.of("Holiday film", task).withGraphicsCard(encoder.usesGraphicsCard());
     * }</pre>
     */
    public JobRequest withGraphicsCard(boolean usesCard) {
        return with(new Settings(settings.key, settings.priority, settings.retries, settings.timeLimit,
                settings.dependencies, usesCard));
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

    Retries retries() {
        return settings.retries;
    }

    List<Job> dependencies() {
        return settings.dependencies;
    }

    boolean usesGraphicsCard() {
        return settings.usesGraphicsCard;
    }

    Optional<Duration> timeLimit() {
        return settings.timeLimit;
    }
}
