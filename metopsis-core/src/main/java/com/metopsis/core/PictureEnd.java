package com.metopsis.core;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds out when the picture of a film ends. The sound can go on for longer, and the length of the file is that of the
 * longest stream.
 */
final class PictureEnd {

    private static final String START = "start_time";
    private static final String LENGTH = "duration";

    /** Matroska files have it, if the program that made them wrote it. */
    private static final String END_TAG = "DURATION";
    private static final Pattern END = Pattern.compile("(\\d{1,4}):(\\d{1,2}):(\\d{1,2}(?:\\.\\d{1,9})?)");

    private PictureEnd() {}

    /** Counted from the start of the film; the length of the file if it isn't known better, or empty. */
    static Optional<Duration> of(MediaInfo film, VideoStream video) {
        return fromLength(film, video)
                .or(() -> Optional.ofNullable(video.tags().get(END_TAG)).flatMap(PictureEnd::fromTag))
                .filter(Duration::isPositive)
                .or(film::duration);
    }

    private static Optional<Duration> fromLength(MediaInfo film, VideoStream video) {
        return seconds(video.properties(), LENGTH).map(length -> length
                .plus(seconds(video.properties(), START).orElse(Duration.ZERO))
                .minus(seconds(film.properties(), START).orElse(Duration.ZERO)));
    }

    private static Optional<Duration> fromTag(String tag) {
        Matcher parts = END.matcher(tag.strip());
        return parts.matches()
                ? seconds(parts.group(3)).map(seconds -> seconds
                        .plusHours(Long.parseLong(parts.group(1)))
                        .plusMinutes(Long.parseLong(parts.group(2))))
                : Optional.empty();
    }

    private static Optional<Duration> seconds(Map<String, String> properties, String name) {
        return Optional.ofNullable(properties.get(name)).flatMap(PictureEnd::seconds);
    }

    private static Optional<Duration> seconds(String number) {
        try {
            BigDecimal seconds = new BigDecimal(number);
            return Optional.of(Duration.ofNanos(seconds.movePointRight(9).longValue()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
