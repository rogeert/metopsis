package com.metopsis.spring;

import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobListener;
import com.metopsis.engine.JobSnapshot;
import com.metopsis.engine.JobState;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Counts jobs and their time. The names of jobs aren't tags: each would be a new row for ever, and they can be private.
 */
final class JobMetrics implements MeterBinder, JobListener {

    static final String JOBS = "metopsis.jobs";
    static final String FINISHED = "metopsis.jobs.finished";
    static final String DURATION = "metopsis.jobs.duration";
    static final String STATE = "state";

    private final JobEngine engine;

    /** Usually one. */
    private final List<MeterRegistry> registries = new CopyOnWriteArrayList<>();

    JobMetrics(JobEngine engine) {
        this.engine = engine;
    }

    /** With every state from the start, so that a chart doesn't begin with a gap. */
    @Override
    public void bindTo(MeterRegistry registry) {
        for (UnfinishedJobs state : UnfinishedJobs.values()) {
            Gauge.builder(JOBS, engine, state::countIn)
                    .description("Jobs that aren't finished").tag(STATE, state.text()).register(registry);
        }
        for (JobState state : JobState.values()) {
            if (state.isFinished()) {
                finished(state, registry);
            }
        }
        registries.add(registry);
    }

    @Override
    public void changed(JobSnapshot job) {
        if (job.state().isFinished()) {
            registries.forEach(registry -> record(job, registry));
        }
    }

    private static void record(JobSnapshot job, MeterRegistry registry) {
        finished(job.state(), registry).increment();
        job.startedAt().ifPresent(start -> Timer.builder(DURATION)
                .description("Time from the start of FFmpeg to the end of the job")
                .tag(STATE, textOf(job.state()))
                .register(registry)
                .record(Duration.between(start, job.finishedAt().orElseThrow())));
    }

    private static Counter finished(JobState state, MeterRegistry registry) {
        return Counter.builder(FINISHED).description("Jobs that ended").tag(STATE, textOf(state)).register(registry);
    }

    private static String textOf(JobState state) {
        return state.name().toLowerCase(Locale.ROOT);
    }
}
