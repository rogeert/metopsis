package com.metopsis.spring;

import com.metopsis.core.FFmpeg;
import com.metopsis.engine.JobEngine;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

/** Up, until the engine is closed. A failed job says nothing about the application, so it changes nothing here. */
final class JobEngineHealthIndicator extends AbstractHealthIndicator {

    private static final String VERSION = "version";

    private final JobEngine engine;
    private final FFmpeg ffmpeg;

    /** @param ffmpeg null if the application has none or several */
    JobEngineHealthIndicator(JobEngine engine, FFmpeg ffmpeg) {
        super("The health of the job engine couldn't be found out.");
        this.engine = engine;
        this.ffmpeg = ffmpeg;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        builder.status(engine.isClosed() ? Status.DOWN
                : Status.UP);
        if (ffmpeg != null) {
            builder.withDetail(VERSION, ffmpeg.version());
        }
        for (UnfinishedJobs state : UnfinishedJobs.values()) {
            builder.withDetail(state.text(), state.countIn(engine));
        }
    }
}
