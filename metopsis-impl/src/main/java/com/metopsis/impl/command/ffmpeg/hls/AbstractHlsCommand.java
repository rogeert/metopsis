package com.metopsis.impl.command.ffmpeg.hls;


import com.github.kokorin.jaffree.ffmpeg.FFmpeg;
import com.github.kokorin.jaffree.ffmpeg.FFmpegResult;
import com.metopsis.api.command.AbstractIOCommand;
import com.metopsis.impl.command.argument.HlsPlaylistType;
import com.metopsis.impl.command.argument.HlsSegmentFilename;
import com.metopsis.impl.command.argument.HlsSegmentTime;
import com.metopsis.impl.command.argument.HlsSegmentsListSize;
import com.metopsis.impl.command.ffmpeg.hls.config.HlsOutputConfig;
import lombok.NonNull;
import lombok.experimental.SuperBuilder;

import java.util.Optional;

/**
 * Base class for FFmpeg HLS commands holding common HLS parameters.
 */
@SuperBuilder
public abstract class AbstractHlsCommand extends AbstractIOCommand<FFmpeg, FFmpegResult> {

    @NonNull
    protected HlsSegmentTime segmentTime;
    @NonNull
    protected HlsPlaylistType playlistType;
    @NonNull
    protected HlsSegmentFilename segmentFilename;
    @NonNull
    protected HlsSegmentsListSize segmentsListSize;
    @NonNull
    protected HlsOutputConfig outputConfig;


    @Override
    public FFmpegResult execute() {
        return Optional.ofNullable(commandInstance)
                .orElse(createCommand())
                .execute();
    }

}
