package com.metopsis.core;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;

/**
 * Reads what FFmpeg writes for {@link Flag#PROGRESS}: blocks of {@code key=value} lines, each closed by the key {@code
 * progress}. Used by one thread only.
 */
final class ProgressParser {

    private static final char SEPARATOR = '=';
    private static final String END_OF_BLOCK = "progress";
    private static final String TIME_IN_MICROSECONDS = "out_time_us";
    private static final String FRAME = "frame";
    private static final String FPS = "fps";
    private static final String SPEED = "speed";
    private static final String SPEED_UNIT = "x";
    private static final String SIZE = "total_size";
    private static final double MILLIS_IN_SECOND = 1000;

    private final Map<String, String> block = new HashMap<>();
    private final Expected expected;
    private Duration time;

    ProgressParser(Expected expected) {
        this.expected = expected;
    }

    /** Whether a line is the last of a block. */
    static boolean endsBlock(String line) {
        int separator = line.indexOf(SEPARATOR);
        return separator >= 0 && line.substring(0, separator).strip().equals(END_OF_BLOCK);
    }

    /** Takes the next line. Returns a progress when a block is complete and FFmpeg has reported a time. */
    Optional<Progress> accept(String line) {
        int separator = line.indexOf(SEPARATOR);
        if (separator < 0) {
            return Optional.empty();
        }
        String key = line.substring(0, separator).strip();
        if (!key.equals(END_OF_BLOCK)) {
            block.put(key, line.substring(separator + 1).strip());
            return Optional.empty();
        }
        Optional<Progress> progress = readBlock();
        block.clear();
        return progress;
    }

    private Optional<Progress> readBlock() {
        number(TIME_IN_MICROSECONDS).ifPresent(micros -> time = Duration.of(micros, ChronoUnit.MICROS));
        if (time == null) {
            return Optional.empty();
        }
        OptionalLong frame = number(FRAME);
        OptionalDouble speed = decimal(SPEED);
        Duration written = timeOf(frame);
        if (written.compareTo(time) <= 0) {
            return Optional.of(progress(time, frame, speed));
        }
        // FFmpeg divides the time that it reports by how long it has worked.
        double factor = Progress.seconds(written) / Progress.seconds(time);
        return Optional.of(progress(written, frame, speed.isPresent() && Double.isFinite(factor)
                ? OptionalDouble.of(speed.getAsDouble() * factor) : OptionalDouble.empty()));
    }

    private Progress progress(Duration written, OptionalLong frame, OptionalDouble speed) {
        return new Progress(written, frame, decimal(FPS), speed, number(SIZE), expected.length());
    }

    /** Zero if the reported time is to be taken. */
    private Duration timeOf(OptionalLong frame) {
        return expected.frameRate().isEmpty() ? Duration.ZERO : Duration.ofMillis(
                Math.round(frame.orElse(0) * MILLIS_IN_SECOND / expected.frameRate().getAsDouble()));
    }

    /** Empty for {@code N/A}, and for the negative values that FFmpeg can report at the start. */
    private OptionalLong number(String key) {
        try {
            long value = Long.parseLong(block.getOrDefault(key, ""));
            return value < 0 ? OptionalLong.empty() : OptionalLong.of(value);
        } catch (NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    private OptionalDouble decimal(String key) {
        String value = block.getOrDefault(key, "");
        String digits = value.endsWith(SPEED_UNIT) ? value.substring(0, value.length() - SPEED_UNIT.length()) : value;
        try {
            double number = Double.parseDouble(digits);
            return Double.isFinite(number) && number >= 0 ? OptionalDouble.of(number) : OptionalDouble.empty();
        } catch (NumberFormatException e) {
            return OptionalDouble.empty();
        }
    }
}
