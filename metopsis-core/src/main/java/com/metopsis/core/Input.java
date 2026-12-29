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
    private final Optional<Duration> start;
    private final Optional<Duration> duration;
    private final List<String> options;

    private Input(String source, Optional<Duration> start, Optional<Duration> duration, List<String> options) {
        this.source = source;
        this.start = start;
        this.duration = duration;
        this.options = options;
    }

    /**
     * Reads a file.
     *
     * <p>If the name of a picture has a number pattern in it, such as {@code scene-%03d.png}, FFmpeg reads all pictures
     * with such names as a film.
     */
    public static Input of(Path file) {
        return new Input(Arguments.file(file), Optional.empty(), Optional.empty(), List.of());
    }

    /** Reads a URL, or anything else that FFmpeg accepts after {@code -i}. For files, use {@link #of(Path)}. */
    public static Input of(String url) {
        return new Input(Arguments.source(url), Optional.empty(), Optional.empty(), List.of());
    }

    /** Skips the beginning, up to {@code time}. */
    public Input startAt(Duration time) {
        if (time.isNegative()) {
            throw new IllegalArgumentException("The start must not be negative, but is " + time + ".");
        }
        return new Input(source, Optional.of(time), duration, options);
    }

    /** Reads only this much. */
    public Input duration(Duration duration) {
        Arguments.positiveSeconds(duration, "The input duration");
        return new Input(source, start, Optional.of(duration), options);
    }

    /**
     * Adds any FFmpeg option for this input. This is the escape hatch for what has no method here.
     *
     * @param name the option with its dash, such as {@code -framerate}
     * @param values its values; none for a switch
     */
    public Input option(String name, String... values) {
        return new Input(source, start, duration, Arguments.withOption(options, name, values));
    }

    /** The file it reads; empty for an address. */
    Optional<Path> file() {
        return Arguments.fileOf(source);
    }

    /** Where it starts; empty for the beginning. */
    Optional<Duration> start() {
        return start;
    }

    /**
     * How much it reads. Its other options can change that, but aren't looked at.
     *
     * @param whole the length of the file; empty if unknown
     */
    Optional<Duration> lengthOf(Optional<Duration> whole) {
        return whole.map(length -> length.minus(start.orElse(Duration.ZERO)))
                .map(rest -> duration.filter(most -> most.compareTo(rest) < 0).orElse(rest))
                .filter(Duration::isPositive);
    }

    /** What it reads, as FFmpeg gets it. */
    String source() {
        return source;
    }

    List<String> arguments() {
        List<String> arguments = new ArrayList<>();
        start.ifPresent(time -> arguments.addAll(List.of(Flag.START.text(), Arguments.seconds(time))));
        duration.ifPresent(time -> arguments.addAll(List.of(Flag.DURATION.text(), Arguments.seconds(time))));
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
