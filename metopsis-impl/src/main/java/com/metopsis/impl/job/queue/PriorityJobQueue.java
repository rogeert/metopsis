package com.metopsis.impl.job.queue;

import com.metopsis.api.job.Job;
import com.metopsis.api.job.JobState;
import lombok.Getter;
import lombok.NonNull;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.PriorityBlockingQueue;

/**
 * Priority-backed FFmpeg job queue that orders jobs by their natural ordering (priority).
 * Provides constant-time lookups by job id and supports capacity limits.
 */
public class PriorityJobQueue implements FfmpegJobQueue {
    private final PriorityBlockingQueue<Job> queue = new PriorityBlockingQueue<>();
    private final Map<UUID, Job> jobMap = new ConcurrentHashMap<>();

    private final int queueSizeLimit;

    @Getter
    private static final PriorityJobQueue instance = new PriorityJobQueue(1000);

    private PriorityJobQueue(int queueSizeLimit) {
        this.queueSizeLimit = queueSizeLimit;
    }

    @Override
    public boolean addJob(@NonNull Job job) {
        if (queue.size() >= queueSizeLimit) {
            return false;
        }

        if (addToMap(job) && addToQueue(job)) {
            return true;
        }
        
        // Rollback if either operation failed
        removeFromMap(job.getId());
        removeFromQueue(job);
        return false;
    }

    @Override
    public Job pollJob() {
        return queue.poll();
    }

    @Override
    public Job getJob(@NonNull UUID jobId) {
        return jobMap.get(jobId);
    }

    @Override
    public void clearQueue() {
        queue.clear();
        jobMap.clear();
    }

    @Override
    public int getQueueSize() {
        return queue.size();
    }

    @Override
    public boolean isEmpty() {
        return queue.isEmpty();
    }

    @Override
    public Job removeJob(@NonNull UUID jobId) {
        Job job = removeFromMap(jobId);
        if (job != null) {
            removeFromQueue(job);
        }
        return job;
    }

    private boolean addToMap(Job job) {
        return jobMap.putIfAbsent(job.getId(), job) == null;
    }

    private Job removeFromMap(UUID jobId) {
        return jobMap.remove(jobId);
    }

    private boolean addToQueue(Job job) {
        return queue.offer(job);
    }

    private boolean removeFromQueue(Job job) {
        return queue.remove(job);
    }

    @Override
    public List<Job> getRunningJobs() {
        return queue.stream()
                .filter(job -> job.getState() == JobState.RUNNING)
                .toList();
    }

    @Override
    public List<Job> getAllJobs() {
        return List.copyOf(jobMap.values());
    }

    @Override
    public List<Job> getPendingJobs() {
        return queue.stream()
                .filter(job -> job.getState() == JobState.QUEUED)
                .toList();
    }
}
