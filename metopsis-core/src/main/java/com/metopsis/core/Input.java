package com.metopsis.core;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A file or URL that FFmpeg reads, with the options that apply to it.
 *
 * <p>Inputs are immutable: every method returns a new one.
 */
public final class Input {

    private final String source;
    private final String startSeconds;
    private final String durationSeconds;
    private final List<String> options;

    private Input(String source, String startSeconds, String durationSeconds, List<String> options) {
        this.source = source;
        this.startSeconds = startSeconds;
        this.durationSeconds = durationSeconds;
        this.options = options;
    }

    /**
     * Reads a file.
     *
     * <p>If the name of a picture has a number pattern in it, such as {@code scene-%03d.png}, FFmpeg reads all pictures
     * with such names as a film.
     */
    public static Input of(Path file) {
        return new Input(Arguments.file(file), null, null, List.of());
    }

    /** Reads a URL, or anything else that FFmpeg accepts after {@code -i}. For files, use {@link #of(Path)}. */
    public static Input of(String url) {
        return new Input(Arguments.source(url), null, null, List.of());
    }

    /** Skips the beginning, up to {@code time}. */
    public Input startAt(Duration time) {
        if (time.isNegative()) {
            throw new IllegalArgumentException("The start must not be negative, but is " + time + ".");
        }
        return new Input(source, Arguments.seconds(time), durationSeconds, options);
    }

    /** Reads only this much. */
    public Input duration(Duration duration) {
        return new Input(source, startSeconds, Arguments.positiveSeconds(duration, "The input duration"), options);
    }

    /**
     * Adds any FFmpeg option for this input. This is the escape hatch for what has no method here.
     *
     * @param name the option with its dash, such as {@code -framerate}
     * @param values its values; none for a switch
     */
    public Input option(String name, String... values) {
        return new Input(source, startSeconds, durationSeconds, Arguments.withOption(options, name, values));
    }

    /** The file it reads; empty for an address. */
    Optional<Path> file() {
        return Arguments.fileOf(source);
    }

    /** What it reads, as FFmpeg gets it. */
    String source() {
        return source;
    }

    List<String> arguments() {
        List<String> arguments = new ArrayList<>();
        if (startSeconds != null) {
            arguments.addAll(List.of(Flag.START.text(), startSeconds));
        }
        if (durationSeconds != null) {
            arguments.addAll(List.of(Flag.DURATION.text(), durationSeconds));
        }
        arguments.addAll(options);
        arguments.addAll(List.of(Flag.INPUT.text(), source));
        return arguments;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Input input && arguments().equals(input.arguments());
    }

    @Override
    public int hashCode() {
        return arguments().hashCode();
    }

    /** The arguments, separated by spaces. For reading only: they aren't quoted for a shell. */
    @Override
    public String toString() {
        return String.join(" ", arguments());
    }
}
