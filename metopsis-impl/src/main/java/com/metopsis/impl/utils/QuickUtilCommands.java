package com.metopsis.impl.utils;

import com.github.kokorin.jaffree.LogLevel;
import com.github.kokorin.jaffree.ffmpeg.FFmpeg;
import com.github.kokorin.jaffree.ffmpeg.NullOutput;
import com.github.kokorin.jaffree.ffprobe.FFprobe;
import com.github.kokorin.jaffree.ffprobe.Stream;
import com.github.kokorin.jaffree.ffprobe.UrlInput;
import lombok.NonNull;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public class QuickUtilCommands {

    private QuickUtilCommands(){}

    public static List<Stream> getStreams(@NonNull String input) {
        return FFprobe.atPath()
                .setInput(UrlInput.fromUrl(input))
                .setLogLevel(LogLevel.QUIET)
                .setShowStreams(true)
                .setShowFormat(true)
                .setShowChapters(true)
                .execute()
                .getStreams();
    }

    public static long getDuration(@NonNull String input) {
        final AtomicLong duration = new AtomicLong();
        FFmpeg.atPath()
                .addInput(com.github.kokorin.jaffree.ffmpeg.UrlInput.fromUrl(input))
                .setOverwriteOutput(true)
                .setLogLevel(LogLevel.QUIET)
                .addOutput(new NullOutput())
                .setProgressListener(progress -> duration.set(progress.getTimeMillis()))
                .execute();
        return duration.get();
    }
}
