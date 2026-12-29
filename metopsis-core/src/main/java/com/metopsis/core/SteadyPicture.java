package com.metopsis.core;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gives a film a steady frame rate from the first moment on. In slideshows and recordings of a screen, a picture can
 * stay for many seconds. Without this, a part that begins meanwhile has no picture until the next one comes.
 */
final class SteadyPicture {

    /** Slideshows have less than one picture per second, and the end of a part couldn't be exact. */
    private static final double LOWEST = 10;

    /** For slow motion. Recordings of a screen can claim 1000 and more. */
    private static final double HIGHEST = 240;

    private static final String USUAL = "30";
    private static final int RECORDINGS = 60;

    /** Phones can begin a film slowly, and then get faster than it claims. */
    private static final double CLEARLY = 0.1;

    /** Interlaced films claim two pictures for each one. */
    private static final double INTERLACED = 2;
    private static final double TOLERANCE = 0.001;

    /**
     * The filter moves each picture to the nearest place. If the start is about half a picture away from one, a tenth
     * of a millisecond decides on the side, and pictures would get lost and doubled. MKV rounds times by more than
     * that.
     */
    private static final double THIRD = 1.0 / 3;

    private static final double NANOS = 1e9;

    private static final Pattern RATE = Pattern.compile("(\\d{1,9}(?:\\.\\d{1,20})?)(?:/(\\d{1,9}))?");

    private SteadyPicture() {}

    /** @param start where FFmpeg begins to read the film */
    static String filter(MediaInfo source, VideoStream film, Duration start) {
        return filter(source, film, start, rateOf(film));
    }

    /** @param rate how many pictures per second it gets: a number or a fraction */
    static String filter(MediaInfo source, VideoStream film, Duration start, String rate) {
        double number = valueOf(rate);
        double begin = (start.minus(StreamEnd.startOf(film.properties())).plus(StreamEnd.startOf(source.properties())))
                .toNanos() / NANOS;
        double pictures = begin * number;
        double phase = pictures - Math.floor(pictures);
        String shift = "";
        if (phase >= THIRD && phase <= 1 - THIRD) {
            Duration third = Duration.ofNanos(Math.round(THIRD / number * NANOS)).truncatedTo(ChronoUnit.MICROS);
            // In microseconds, because some formats only count whole pictures.
            shift = "settb=AVTB,setpts=PTS-" + Arguments.seconds(third) + "/TB,";
        }
        return shift + "fps=" + rate + ":start_time=0";
    }

    /** Fast enough for each picture, also where the average is lower because some of them stay longer. */
    private static String rateOf(VideoStream film) {
        double average = film.frameRate().orElse(0);
        String claimed = film.properties().getOrDefault(ProbeKey.R_FRAME_RATE.text(), "");
        double highest = claimedRate(film);
        boolean isFasterLater = highest >= LOWEST && average > highest * (1 + CLEARLY) && average <= RECORDINGS;
        if (highest > HIGHEST || isFasterLater) {
            return String.valueOf(RECORDINGS);
        }
        boolean isInterlaced = Math.abs(highest / average - INTERLACED) < TOLERANCE;
        if (highest >= LOWEST && highest >= average && !isInterlaced) {
            return claimed;
        }
        return average >= LOWEST && average <= HIGHEST
                ? BigDecimal.valueOf(average).stripTrailingZeros().toPlainString() : USUAL;
    }

    /** The rate that the container names; 0 if it doesn't. */
    static double claimedRate(VideoStream film) {
        return valueOf(film.properties().getOrDefault(ProbeKey.R_FRAME_RATE.text(), ""));
    }

    private static double valueOf(String rate) {
        Matcher parts = RATE.matcher(rate);
        if (!parts.matches()) {
            return 0;
        }
        double value = Double.parseDouble(parts.group(1))
                / (parts.group(2) == null ? 1 : Double.parseDouble(parts.group(2)));
        return Double.isFinite(value) ? value : 0;
    }
}
