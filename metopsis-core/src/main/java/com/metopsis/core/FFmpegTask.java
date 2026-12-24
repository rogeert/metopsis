package com.metopsis.core;

/** What FFmpeg can run: a command, or an HLS package. */
public sealed interface FFmpegTask permits FFmpegCommand, HlsPackage {

    /**
     * The same task, but if it fails, the files that it has made are deleted, so that it can run again. Without this,
     * they stay.
     *
     * <p>Only files that are certain to come from this run are deleted. A series of pictures, segments, playlists and
     * other files that FFmpeg names itself stay, except in an {@link HlsPackage}. Nothing is deleted if the run was
     * stopped, or if {@code overwrite()} was called: then the next run replaces the files anyway.
     */
    FFmpegTask deleteOutputOnFailure();
}
