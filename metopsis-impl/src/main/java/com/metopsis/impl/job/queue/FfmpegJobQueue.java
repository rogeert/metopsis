package com.metopsis.impl.job.queue;

import com.metopsis.api.job.Job;
import com.metopsis.api.job.queue.JobQueue;

import java.util.List;


public interface FfmpegJobQueue extends JobQueue<Job> {

    List<Job> getRunningJobs();

    List<Job> getAllJobs();

    List<Job> getPendingJobs();

}
