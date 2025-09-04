package com.metopsis.api.command;

import com.metopsis.api.job.progress.ProgressListener;
import lombok.NonNull;

import java.util.concurrent.CompletableFuture;


public interface Command<R> {

    /**
     * Gets a description of this command for documentation or display purposes.
     * 
     * @return a CommandDescription containing information about this command
     */
    CommandDescription getDescription();

    void addListener(@NonNull ProgressListener progressListener);

    /**
     * Executes this command synchronously and returns the result.
     * 
     * @return the result of the command execution
     */
    R execute();
    /**
     * Executes this command asynchronously using CompletableFuture.
     * This is a default implementation that wraps the synchronous execute() method.
     * 
     * @return a CompletableFuture that will complete with the command result
     */
    default CompletableFuture<R> executeAsync(){
        return CompletableFuture.supplyAsync(this::execute);
    }
}
