package com.metopsis.core;

import java.nio.file.Path;

/**
 * The entry point: an installed FFmpeg.
 *
 * <p>Create one with {@link #find()} or {@link #in(Path)} and keep it: it has no state that changes, so any number of
 * threads can share it.
 */
public final class FFmpeg {

    private final String version;
    private final Prober prober;

    private FFmpeg(BinaryFinder.Binaries binaries) {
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
}
