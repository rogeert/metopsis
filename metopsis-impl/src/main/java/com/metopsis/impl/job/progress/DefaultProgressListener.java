package com.metopsis.impl.job.progress;

import com.github.kokorin.jaffree.ffmpeg.FFmpegProgress;
import com.metopsis.api.job.DefaultJobEvent;
import com.metopsis.api.job.progress.JobProgress;
import com.metopsis.api.job.progress.ProgressListener;
import com.metopsis.impl.job.FfmpegJob;
import com.metopsis.impl.job.statemachine.JobMachineState;
import lombok.NonNull;

import java.util.Objects;

public class DefaultProgressListener implements ProgressListener {

    private final JobMachineState jobMachineState;
    private final FfmpegJob ffmpegJob;

    public DefaultProgressListener(@NonNull final JobMachineState jobMachineState, @NonNull final FfmpegJob ffmpegJob) {
        this.jobMachineState = Objects.requireNonNull(jobMachineState, "JobMachineState must not be null");
        this.ffmpegJob = Objects.requireNonNull(ffmpegJob, "FfmpegJob must not be null");
    }

    @Override
    public void progress(@NonNull JobProgress progress) {
        jobMachineState.transition(ffmpegJob, DefaultJobEvent.PROGRESS_UPDATE);
    }
}
