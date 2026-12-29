package com.metopsis.core;

import java.util.List;

/**
 * What FFmpeg can run: a command, an HLS package, or pictures for a seek bar. A minor version may add another kind, so
 * a {@code switch} over it needs a {@code default}.
 */
public sealed interface FFmpegTask permits FFmpegCommand, HlsPackage, SeekBarPreviews {

    /**
     * The same task, but if it fails, the files that it has made are deleted, so that it can run again. Without this,
     * they stay.
     *
     * <p>Only files that are certain to come from this run are deleted. A series of pictures, segments, playlists and
     * other files that FFmpeg names itself stay, except in an {@link HlsPackage} and with
     * {@link SeekBarPreviews}. Nothing is deleted if the run was
     * stopped, or if {@code overwrite()} was called: then the next run replaces the files anyway.
     */
    FFmpegTask deleteOutputOnFailure();

    /**
     * What FFmpeg gets, for example to show it before the start. Nothing is started or checked on the disk. This is
     * exact, so it can have logins in it; {@link FFmpegRun#log()} hides them.
     *
     * @throws IllegalArgumentException if the settings don't fit the film or each other
     */
    List<String> arguments();
}
