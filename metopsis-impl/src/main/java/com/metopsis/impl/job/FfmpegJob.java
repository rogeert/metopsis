package com.metopsis.impl.job;

import com.github.kokorin.jaffree.ffmpeg.FFmpegResult;
import com.metopsis.api.command.IOCommand;
import com.metopsis.api.job.AbstractJob;
import com.metopsis.api.job.DefaultJobType;
import com.metopsis.api.job.JobType;
import lombok.experimental.SuperBuilder;


@SuperBuilder()
public class FfmpegJob extends AbstractJob<IOCommand<FFmpegResult>, FFmpegResult> {


    /**
     * Returns the job type as {@link DefaultJobType#FFMPEG}.
     */
    @Override
    public JobType getType() {
        return DefaultJobType.FFMPEG;
    }


}
