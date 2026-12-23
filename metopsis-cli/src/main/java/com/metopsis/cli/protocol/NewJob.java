package com.metopsis.cli.protocol;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A job to add.
 *
 * @param inputs each one the full path of a file, or an address such as {@code https://example.com/live.m3u8}. More
 *     than one only to join them
 * @param output the full path of the file or folder to make
 * @param length how long the result will be; empty if unknown
 */
public record NewJob(
        List<String> inputs, String output, IfTaken ifTaken, Settings settings, Optional<Duration> length) {

    /** Checks that nothing is null, and the number of inputs. */
    public NewJob {
        inputs = List.copyOf(inputs);
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(ifTaken, "ifTaken");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(length, "length");
        if (inputs.isEmpty() || inputs.size() > 1 && !(settings instanceof Settings.Join)) {
            throw new IllegalArgumentException("A job has one input, unless it joins films, but not " + inputs.size());
        }
    }

    /** A job with one input. */
    public NewJob(String input, String output, IfTaken ifTaken, Settings settings, Optional<Duration> length) {
        this(List.of(input), output, ifTaken, settings, length);
    }
}
