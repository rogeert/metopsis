package com.metopsis.core;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Checks and formats the pieces of an argument list. */
final class Arguments {

    static final String OPTION_PREFIX = "-";
    static final String STANDARD_STREAM = "-";

    /** The format that writes no output. */
    static final String NULL_FORMAT = "null";

    static final String KILOBITS = "k";

    /** Instead of the number of an input: take the tags or chapters of none. */
    static final String FROM_NO_INPUT = "-1";

    private static final String PIPE_PROTOCOL = "pipe:";

    /** Where FFmpeg writes its progress. */
    static final String STANDARD_OUTPUT = PIPE_PROTOCOL + "1";

    private static final String FILE_PROTOCOL = "file:";

    /** Such as {@code https:}. A single letter is a drive. */
    private static final Pattern PROTOCOL = Pattern.compile("[A-Za-z][A-Za-z0-9+.,-]+:");

    private static final int NANOSECOND_DIGITS = 9;
    private static final int MICROSECOND_DIGITS = 6;

    private Arguments() {}

    /** The prefix stops FFmpeg from reading a name such as {@code -a.mp4} or {@code a:b.mp4} as something else. */
    static String file(Path file) {
        return FILE_PROTOCOL + requireText(file.toString(), "The file name");
    }

    /** With {@code /} on Windows too: FFmpeg's HLS and DASH outputs don't understand backslashes. */
    static String portableFile(Path file) {
        return file(file).replace(File.separatorChar, '/');
    }

    /** The file that FFmpeg reads for this source; empty for an address. */
    static Optional<Path> fileOf(String source) {
        try {
            if (source.startsWith(FILE_PROTOCOL)) {
                return Optional.of(Path.of(source.substring(FILE_PROTOCOL.length())));
            }
            return PROTOCOL.matcher(source).lookingAt() ? Optional.empty() : Optional.of(Path.of(source));
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    /** Text that FFmpeg can read from: anything but the streams that Metopsis needs itself. */
    static String source(String url) {
        requireText(url, "The input");
        if (isStandardStream(url)) {
            throw standardStreamRejected(url);
        }
        return url;
    }

    static String requireText(String value, String what) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be empty.");
        }
        return value;
    }

    static boolean isStandardStream(String target) {
        return target.equals(STANDARD_STREAM) || target.startsWith(PIPE_PROTOCOL);
    }

    static IllegalArgumentException standardStreamRejected(String target) {
        return new IllegalArgumentException("\"" + target + "\" can't be used: Metopsis needs stdin, stdout and stderr"
                + " to control FFmpeg. Use a file or a URL.");
    }

    static void rejectReserved(String argument) {
        ReservedOption.of(argument).ifPresent(reserved -> {
            throw new IllegalArgumentException("\"" + argument + "\" is set by Metopsis. " + reserved.advice());
        });
    }

    /** {@code options} followed by one more option and its values. */
    static List<String> withOption(List<String> options, String name, String... values) {
        if (!name.startsWith(OPTION_PREFIX) || name.equals(OPTION_PREFIX)) {
            throw new IllegalArgumentException("An option name starts with \"-\", but this one is \"" + name + "\".");
        }
        if (name.equals(Flag.INPUT.text())) {
            throw new IllegalArgumentException("\"" + name + "\" adds an input. Use Input.of(...) for that.");
        }
        rejectReserved(name);
        List<String> result = new ArrayList<>(options);
        result.add(name);
        result.addAll(List.of(values));
        return List.copyOf(result);
    }

    static int requireAtLeast(int minimum, int value, String what) {
        if (value < minimum) {
            throw new IllegalArgumentException(what + " must be at least " + minimum + ", but is " + value + ".");
        }
        return value;
    }

    /** Also refuses what isn't a number. */
    static double requireWithin(double lowest, double highest, double value, String what) {
        if (!(value >= lowest && value <= highest)) {
            throw new IllegalArgumentException(
                    what + " goes from " + lowest + " to " + highest + ", but is " + value + ".");
        }
        return value;
    }

    static String fadeStart(Duration start) {
        if (start.isNegative()) {
            throw new IllegalArgumentException("A fade can't start before the film, but starts at " + start + ".");
        }
        return seconds(start);
    }

    /** Seconds with up to six decimals, the finest that FFmpeg reads. */
    static String seconds(Duration duration) {
        return exactSeconds(duration).toPlainString();
    }

    static String positiveSeconds(Duration duration, String what) {
        if (exactSeconds(duration).signum() <= 0) {
            throw new IllegalArgumentException(what + " must be at least one microsecond, but is " + duration + ".");
        }
        return seconds(duration);
    }

    private static BigDecimal exactSeconds(Duration duration) {
        Objects.requireNonNull(duration, "duration");
        return BigDecimal.valueOf(duration.getSeconds())
                .add(BigDecimal.valueOf(duration.getNano(), NANOSECOND_DIGITS))
                .setScale(MICROSECOND_DIGITS, RoundingMode.DOWN)
                .stripTrailingZeros();
    }
}
