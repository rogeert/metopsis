package com.metopsis.api.job;


import com.metopsis.api.command.Command;
import com.metopsis.api.exceptions.JobDependenciesNotCompletedException;
import com.metopsis.api.job.progress.JobProgress;
import com.metopsis.api.job.progress.ProgressListener;
import com.metopsis.api.job.queue.JobQueue;
import com.metopsis.api.job.statemachine.StateMachine;
import lombok.Builder;
import lombok.NonNull;
import lombok.Singular;
import lombok.experimental.SuperBuilder;
import lombok.experimental.Tolerate;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Abstract implementation of the Job interface providing common functionality for job management.
 *
 * @param <T> The type of command associated with the job.
 */
@SuperBuilder(toBuilder = true)
public abstract class AbstractJob<T extends Command<R>, R> implements Job {

    @Builder.Default
    protected final UUID id = UUID.randomUUID();

    protected JobType defaultJobType;

    protected JobProgress progress;

    @Singular("addProgressListener")
    protected final List<ProgressListener> progressListeners = new CopyOnWriteArrayList<>();

    @NonNull
    protected StateMachine<Job, JobEvent> stateMachine;

    @Builder.Default
    protected final AtomicReference<JobState> state = new AtomicReference<>(JobState.CREATED);

    @Builder.Default
    protected final AtomicReference<JobPriority> priority = new AtomicReference<>(JobLevelPriority.LOW);

    @Builder.Default
    protected final Instant createdAt = Instant.now();

    @Builder.Default
    protected final AtomicReference<Instant> startedAt = new AtomicReference<>();

    @Builder.Default
    protected final AtomicReference<Instant> completedAt = new AtomicReference<>();

    @Builder.Default
    protected final AtomicReference<Throwable> error = new AtomicReference<>();

    @Singular("datum")
    protected final Set<JobDetail> dependencies = ConcurrentHashMap.newKeySet();

    @NonNull
    protected final T command;

    public abstract static class AbstractJobBuilder<T extends Command<R>, R, C extends AbstractJob<T, R>, B extends AbstractJobBuilder<T, R, C, B>> {

        public C buildJob() {
            final C job = build();
            job.command.addListener(progress -> {
                job.setProgress(progress);
                job.stateMachine.transition(job, DefaultJobEvent.PROGRESS_UPDATE);
            });

            job.progressListeners.forEach(
                    job.command::addListener
            );

            return job;
        }
    }


    /**
     * Handles the state change of the job. This method can be overridden by subclasses to add custom behavior
     * when the job state changes.
     *
     * @param state The new state of the job.
     */
    protected void handleJobStateChange(@NonNull final JobState state) {
        if (state == JobState.QUEUED) {
            startedAt.set(Instant.now());
        } else if (state == JobState.COMPLETED) {
            completedAt.set(Instant.now());
        }
    }

    @Override
    public Optional<JobProgress> getProgress() {
        return Optional.ofNullable(progress);
    }

    public void setProgress(@NonNull JobProgress progress) {
        this.progress = progress;
    }

    @Override
    @Tolerate
    public void updateState(@NonNull final JobState newState) {
        switch (newState) {
            case RUNNING:
                if (!areDependenciesCompleted())
                    throw new JobDependenciesNotCompletedException("Cannot start job while dependencies are not completed");

                startedAt.set(Instant.now());
                break;
            case COMPLETED:
                completedAt.set(Instant.now());
                break;
            default:
                // No action needed for other states
                break;
        }

        this.state.set(newState);
    }

    @Override
    public void run(){
        command.execute();
    }

    @Override
    public @NonNull UUID getId() {
        return id;
    }

    @Override
    public JobType getType() {
        return defaultJobType;
    }

    @Override
    public JobState getState() {
        return state.get();
    }

    @Override
    public JobPriority getPriority() {
        return priority.get();
    }

    @Override
    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public Instant startedAt() {
        return startedAt.get();
    }

    @Override
    public Instant completedAt() {
        return completedAt.get();
    }

    @Override
    public Throwable getError() {
        return error.get();
    }

    @Override
    public Set<JobDetail> getDependencies() {
        return Collections.unmodifiableSet(dependencies);
    }

    @Override
    public void addDependency(final @NonNull JobDetail job) {
        if (job == this) {
            throw new IllegalArgumentException("Job cannot depend on itself");
        }
        dependencies.add(job);
    }

    @Override
    public void removeDependency(@NonNull final JobDetail job) {
        dependencies.remove(job);
    }

    @Override
    public boolean areDependenciesCompleted() {
        return dependencies.stream()
                .allMatch(job -> job.getState() == JobState.COMPLETED);
    }

    @Override
    public void queue(@NonNull JobQueue<Job> queue) {
        if (queue.addJob(this)) {
            stateMachine.transition(this, DefaultJobEvent.QUEUE);
        }
    }

}
