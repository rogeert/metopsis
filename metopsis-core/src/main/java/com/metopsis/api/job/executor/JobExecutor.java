package com.metopsis.api.job.executor;

import com.metopsis.api.command.Command;
import com.metopsis.api.job.Job;
import lombok.NonNull;

import java.util.concurrent.CompletableFuture;


/**
 * A job executor that can execute jobs synchronously or asynchronously.
 *
 * @param <T> the type of job to execute
 */
public interface JobExecutor<T extends Job> extends AutoCloseable {

    /**
     * Executes the given job synchronously in the current thread.
     *
     * @param job the job to execute
     * @return the execution result
     */
    void execute(@NonNull T job);

    /**
     * Executes the given job asynchronously using an internal executor.
     *
     * @param job the job to execute
     * @return a future that completes with the execution result
     */
    void executeAsync(@NonNull T job);

    /**
     * Attempts to cancel the given job if it is currently executing.
     *
     * @param job the job to cancel
     */
    void cancel(@NonNull T job);
}
