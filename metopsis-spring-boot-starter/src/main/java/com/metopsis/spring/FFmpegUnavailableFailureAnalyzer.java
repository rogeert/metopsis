package com.metopsis.spring;

import com.metopsis.core.FFmpegUnavailableException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Tells how to get an application going that found no usable FFmpeg. */
final class FFmpegUnavailableFailureAnalyzer extends AbstractFailureAnalyzer<FFmpegUnavailableException> {

    private static final String ACTION = """
            Install FFmpeg and put it on the PATH, or set the property metopsis.ffmpeg.home to the folder that holds \
            ffmpeg and ffprobe.
            To start without FFmpeg, set metopsis.enabled=false. Then there are no FFmpeg and JobEngine beans, so \
            nothing may inject them.""";

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, FFmpegUnavailableException cause) {
        return new FailureAnalysis(cause.getMessage(), ACTION, cause);
    }
}
