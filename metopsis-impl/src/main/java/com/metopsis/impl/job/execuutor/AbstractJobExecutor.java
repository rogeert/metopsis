package com.metopsis.impl.job.execuutor;

import com.metopsis.api.job.DefaultJobEvent;
import com.metopsis.api.job.Job;
import com.metopsis.api.job.executor.JobExecutor;
import com.metopsis.impl.job.queue.FfmpegJobQueue;
import com.metopsis.impl.job.statemachine.JobMachineState;
import lombok.Getter;
import lombok.NonNull;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.*;

/**
 * Implementation of JobExecutor that manages job execution using a thread pool
 * and scheduled job polling from PriorityJobQueue.
 */

@Slf4j
public class AbstractJobExecutor<J extends Job> implements JobExecutor<J> {

    @Getter
    private final ExecutorService executorService;
    private final ScheduledExecutorService scheduledExecutorService;
    private final JobMachineState jobMachineState;
    private final FfmpegJobQueue jobQueue;
    private final Duration pollInterval;
    private final Map<UUID, Future<?>> activeJobs;
    private ScheduledFuture<?> pollTask;

    public AbstractJobExecutor(
            final int threadPoolSize,
            @NonNull final Duration pollInterval,
            @NonNull final JobMachineState jobMachineState,
            @NonNull final FfmpegJobQueue jobQueue) {
        this.executorService = Executors.newFixedThreadPool(threadPoolSize);
        this.scheduledExecutorService = Executors.newSingleThreadScheduledExecutor();
        this.jobMachineState = Objects.requireNonNull(jobMachineState, "JobMachineState cannot be null");
        this.jobQueue = jobQueue;
        this.pollInterval = Objects.requireNonNull(pollInterval, "Poll interval cannot be null");
        this.activeJobs = new ConcurrentHashMap<>();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                this.close();
                log.info("Resource closed on shutdown.");
            } catch (Exception e) {
                log.error("Error closing resources on shutdown", e);
            }
        }));
        startJobPolling();
    }

    private void startJobPolling() {
        pollTask = scheduledExecutorService.scheduleAtFixedRate(
                this::pollAndExecuteJobs,
                0,
                pollInterval.toMillis(),
                TimeUnit.MILLISECONDS
        );
    }

    private void pollAndExecuteJobs() {
        Job job = jobQueue.pollJob();
        while (job != null) {
            log.info("Processing job: {}", job.getId());
            if (job.areDependenciesCompleted()) {
                // Execute the job if dependencies are complete
                log.info("Completed processing job: {}", job.getId());
                executeAsync(job);
            } else {
                // Put back in queue if dependencies aren't complete
                jobQueue.addJob(job);
            }
            // Poll for the next job
            log.info("Polling for next job...");
            job = jobQueue.pollJob();
        }
    }

    @Override
    public void execute(@NonNull Job job) {
        try {
            if (!jobMachineState.canTransition(job, DefaultJobEvent.START)) {
                throw new IllegalStateException("Job cannot be started in the current state: " + job.getState());
            }

            jobMachineState.transition(job, DefaultJobEvent.START);
            job.run();
            jobMachineState.transition(job, DefaultJobEvent.COMPLETE);
        } catch (Exception e) {
            log.error("Error executing job: {}", job.getId(), e);
            jobMachineState.transition(job, DefaultJobEvent.FAIL);
        }
    }

    @Override
    public void executeAsync(@NonNull Job job) {
        Future<?> executionFuture = executorService.submit(() -> {
            try {
                log.info("Executing job: {}", job.getId());
                execute(job);
            } catch (Exception e) {
                log.error("Error executing job: {}", job.getId(), e);
            } finally {
                activeJobs.remove(job.getId());
            }
        });
        activeJobs.put(job.getId(), executionFuture);
    }
    @Override
    public void cancel(@NonNull Job job) {
        Future<?> future = activeJobs.get(job.getId());
        if (future != null && !future.isDone()) {
            future.cancel(true);
            jobMachineState.transition(job, DefaultJobEvent.CANCEL);
        }
    }

    public void shutdown() {
        if (pollTask != null) {
            pollTask.cancel(false);
        }

        jobQueue.getAllJobs().forEach(this::cancel);
        jobQueue.clearQueue();

        executorService.shutdown();
        scheduledExecutorService.shutdown();
    }

    @Override
    public void close() throws Exception {
        shutdown();
    }
}