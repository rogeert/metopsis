package com.metopsis.cli.client;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Times in a film as people type them: {@code 90}, {@code 90.5}, {@code 1:30} or {@code 1:02:03.5}. */
public final class Times {

    /** Behind a colon come at most 59. The first part can be larger, such as in {@code 90:00}. */
    private static final Pattern TIME = Pattern.compile(
            "(?:(?:(?<hours>\\d{1,6}):(?=[0-5]?\\d:))?(?<minutes>\\d{1,6}):(?=[0-5]?\\d(?:\\.|$)))?"
                    + "(?<seconds>\\d{1,8})(?:\\.(?<fraction>\\d{1,9}))?");

    private static final int DIGITS_OF_NANOS = 9;

    private Times() {}

    /** @throws IllegalArgumentException if this isn't a time, with a message for the user */
    public static Duration parse(String typed) {
        Matcher time = TIME.matcher(typed.strip());
        if (!time.matches()) {
            throw new IllegalArgumentException("This isn't a time: " + typed
                    + ". Write 1:30, or 90 for seconds.");
        }
        String fraction = time.group("fraction") == null ? "" : time.group("fraction");
        return Duration.ofHours(numberIn(time.group("hours")))
                .plusMinutes(numberIn(time.group("minutes")))
                .plusSeconds(numberIn(time.group("seconds")))
                .plusNanos(numberIn(fraction + "0".repeat(DIGITS_OF_NANOS - fraction.length())));
    }

    private static long numberIn(String digits) {
        return digits == null ? 0 : Long.parseLong(digits);
    }

    /** As {@link #parse} reads it, such as {@code 1:30} or {@code 1:02:03.5}. */
    public static String write(Duration time) {
        String seconds = String.format(Locale.ROOT, "%02d", time.toSecondsPart());
        if (time.toNanosPart() > 0) {
            seconds += ("." + String.format(Locale.ROOT, "%09d", time.toNanosPart())).replaceAll("0+$", "");
        }
        return time.toHours() > 0
                ? time.toHours() + String.format(Locale.ROOT, ":%02d:", time.toMinutesPart()) + seconds
                : time.toMinutesPart() + ":" + seconds;
    }
}
