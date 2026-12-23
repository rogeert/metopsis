package com.metopsis.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The entry point: an installed FFmpeg.
 *
 * <p>Create one with {@link #find()} or {@link #in(Path)} and keep it: it has no state that changes, so any number of
 * threads can share it.
 */
public final class FFmpeg {

    private final Path executable;
    private final String version;
    private final Prober prober;

    private FFmpeg(BinaryFinder.Binaries binaries) {
        this.executable = binaries.ffmpeg();
        this.version = VersionCheck.check(binaries);
        this.prober = new Prober(binaries.ffprobe());
    }

    /**
     * Uses the FFmpeg in the folder that the environment variable {@code METOPSIS_FFMPEG_HOME} names or, if it isn't
     * set, the one on the {@code PATH}.
     *
     * @throws FFmpegUnavailableException if there is none, or it is older than 6.1 or doesn't work; also if the thread
     *     is interrupted meanwhile, and then it stays interrupted
     */
    public static FFmpeg find() {
        return new FFmpeg(BinaryFinder.find(System::getenv));
    }

    /**
     * Uses the FFmpeg in this folder, or in its {@code bin} folder.
     *
     * @throws FFmpegUnavailableException if there is none, or it is older than 6.1 or doesn't work; also if the thread
     *     is interrupted meanwhile, and then it stays interrupted
     */
    public static FFmpeg in(Path folder) {
        return new FFmpeg(BinaryFinder.in(folder));
    }

    /** The version as FFmpeg states it, such as {@code 9.1-essentials_build-www.gyan.dev}. */
    public String version() {
        return version;
    }

    /**
     * Finds out what is in a file.
     *
     * @throws FFmpegFailedException if ffprobe can't read it, or needs more than 30 seconds
     * @throws InterruptedException if the thread is interrupted; ffprobe is stopped first
     */
    public MediaInfo probe(Path file) throws InterruptedException {
        return prober.probe(Arguments.file(file));
    }

    /**
     * Finds out what is behind a URL, or anything else that FFmpeg can read. For files, use {@link #probe(Path)}.
     *
     * @throws FFmpegFailedException if ffprobe can't read it, or needs more than 30 seconds
     * @throws InterruptedException if the thread is interrupted; ffprobe is stopped first
     */
    public MediaInfo probe(String url) throws InterruptedException {
        return prober.probe(Arguments.source(url));
    }

    /**
     * Runs a command and waits for its end.
     *
     * @throws FFmpegFailedException if the run fails
     * @throws InterruptedException if the thread is interrupted; FFmpeg is stopped first
     * @throws IllegalArgumentException if Windows can't pass on an argument
     * @throws IllegalStateException if the program is already exiting
     */
    public RunResult run(FFmpegCommand command) throws InterruptedException {
        return run(command, progress -> {});
    }

    /**
     * Runs a command and waits for its end, with progress.
     *
     * @param listener gets the progress about twice per second, on a thread of its own. If it is slow, it misses some
     *     updates, but gets the last one. If it fails, the run goes on
     * @throws FFmpegFailedException if the run fails
     * @throws InterruptedException if the thread is interrupted; FFmpeg is stopped first
     * @throws IllegalArgumentException if Windows can't pass on an argument
     * @throws IllegalStateException if the program is already exiting
     */
    public RunResult run(FFmpegCommand command, Consumer<Progress> listener) throws InterruptedException {
        return start(command, listener).awaitOrStop();
    }

    /**
     * Starts a command in the background. Close the returned run when you are done with it.
     *
     * @throws IllegalArgumentException if Windows can't pass on an argument
     * @throws IllegalStateException if the program is already exiting
     */
    public FFmpegRun start(FFmpegCommand command) {
        return start(command, progress -> {});
    }

    /**
     * Starts a command in the background, with progress. Close the returned run when you are done with it.
     *
     * @param listener gets the progress, as in {@link #run(FFmpegCommand, Consumer)}
     * @throws IllegalArgumentException if Windows can't pass on an argument
     * @throws IllegalStateException if the program is already exiting
     */
    public FFmpegRun start(FFmpegCommand command, Consumer<Progress> listener) {
        Objects.requireNonNull(listener, "listener");
        List<String> commandLine = new ArrayList<>(List.of(executable.toString()));
        commandLine.addAll(command.arguments());
        return FFmpegRun.start(List.copyOf(commandLine), listener);
    }
}
