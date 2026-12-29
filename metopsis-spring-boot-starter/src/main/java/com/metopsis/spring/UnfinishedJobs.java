package com.metopsis.spring;

import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobState;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** What the health and the metrics of an application say about the jobs that aren't finished. */
enum UnfinishedJobs {
    QUEUED(EnumSet.of(JobState.QUEUED)),
    /** FFmpeg still works while it is being stopped. */
    RUNNING(EnumSet.of(JobState.RUNNING, JobState.STOPPING));

    private final Set<JobState> states;

    UnfinishedJobs(Set<JobState> states) {
        this.states = states;
    }

    long countIn(JobEngine engine) {
        return engine.snapshots().stream().filter(job -> states.contains(job.state())).count();
    }

    String text() {
        return name().toLowerCase(Locale.ROOT);
    }
}
