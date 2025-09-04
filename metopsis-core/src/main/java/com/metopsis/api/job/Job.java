package com.metopsis.api.job;

import com.metopsis.api.job.progress.JobProgress;
import com.metopsis.api.job.queue.JobQueue;
import lombok.NonNull;


import java.util.Optional;
import java.util.Set;


public interface Job extends JobDetail {


    void run();


    Set<JobDetail> getDependencies();
    
    /**
     * Adds a dependency on another job.
     *
     * @param job the job that must complete first (must not be null, cannot be this job)
     */
    void addDependency(@NonNull JobDetail job);
    
    /**
     * Removes a dependency.
     *
     * @param job the job to remove (must not be null)
     */
    void removeDependency(@NonNull JobDetail job);
    
    /**
     * Whether all dependencies have reached the {@link JobState#COMPLETED} state.
     *
     * @return true if all dependencies completed; false otherwise
     */
    boolean areDependenciesCompleted();

    Optional<JobProgress> getProgress();

    void queue(@NonNull JobQueue<Job> queue);

}
