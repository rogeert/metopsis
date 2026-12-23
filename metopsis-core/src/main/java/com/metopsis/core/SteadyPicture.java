package com.metopsis.core;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gives a film a steady frame rate from the first moment on. In slideshows and recordings of a screen, a picture can stay
 * for many seconds. Without this, a part that begins meanwhile has no picture until the next one comes.
 */
final class SteadyPicture {

    /** Slideshows have less than one picture per second, and the end of a part couldn't be exact. */
    private static final double LOWEST = 10;

    /** For slow motion. Recordings of a screen can claim 1000 and more. */
    private static final double HIGHEST = 240;

    private static final String USUAL = "30";
    private static final String USUAL_FOR_RECORDINGS = "60";

    /** Interlaced films claim two pictures for each one. */
    private static final double INTERLACED = 2;
    private static final double TOLERANCE = 0.001;

    private static final Pattern FRACTION = Pattern.compile("(\\d{1,9})/(\\d{1,9})");

    private SteadyPicture() {}

    static String filter(VideoStream film) {
        return "fps=" + rateOf(film) + ":start_time=0";
    }

    /** Fast enough for each picture, also where the average is lower because some of them stay longer. */
    private static String rateOf(VideoStream film) {
        double average = film.frameRate().orElse(0);
        String claimed = film.properties().getOrDefault(ProbeKey.R_FRAME_RATE.text(), "");
        double highest = valueOf(claimed);
        if (highest > HIGHEST) {
            return USUAL_FOR_RECORDINGS;
        }
        boolean isInterlaced = Math.abs(highest / average - INTERLACED) < TOLERANCE;
        if (highest >= LOWEST && !isInterlaced) {
            return claimed;
        }
        return average >= LOWEST && average <= HIGHEST
                ? BigDecimal.valueOf(average).stripTrailingZeros().toPlainString() : USUAL;
    }

    private static double valueOf(String fraction) {
        Matcher parts = FRACTION.matcher(fraction);
        double value = parts.matches() ? Double.parseDouble(parts.group(1)) / Double.parseDouble(parts.group(2)) : 0;
        return Double.isFinite(value) ? value : 0;
    }
}
