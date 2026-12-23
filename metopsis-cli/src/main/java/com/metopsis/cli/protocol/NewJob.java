package com.metopsis.cli.protocol;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * A job to add.
 *
 * @param input the full path of a file, or an address such as {@code https://example.com/live.m3u8}
 * @param output the full path of the file or folder to make
 * @param length how long the result will be; empty if unknown
 */
public record NewJob(String input, String output, IfTaken ifTaken, Settings settings, Optional<Duration> length) {

    /** Checks that nothing is null. */
    public NewJob {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(ifTaken, "ifTaken");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(length, "length");
    }
}
