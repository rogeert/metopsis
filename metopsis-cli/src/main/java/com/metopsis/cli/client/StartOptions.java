package com.metopsis.cli.client;

import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * How to start the service.
 *
 * @param ffmpegFolder where FFmpeg is; empty to look for it
 * @param maxRunning how many jobs run at once; empty for the usual number
 */
public record StartOptions(Optional<Path> ffmpegFolder, OptionalInt maxRunning) {

    /** Nothing special. */
    public static final StartOptions NONE = new StartOptions(Optional.empty(), OptionalInt.empty());
}
