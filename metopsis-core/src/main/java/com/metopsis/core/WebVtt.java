package com.metopsis.core;

import java.time.Duration;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Makes a WebVTT file that FFmpeg wrote fit the segments of an HLS package. */
final class WebVtt {

    /**
     * The second line says that the times in the file are those in the segments. Without it, players may count from the
     * first segment.
     */
    private static final String HEADER = "WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000";

    private static final String BLANK_LINE = "\n\n";
    private static final Pattern BLANK_LINES = Pattern.compile("\\R{2,}");

    /** The start and the end of a cue. FFmpeg writes times below zero like {@code 00:-9.-500}. */
    private static final Pattern TIMES = Pattern.compile("^([0-9:.-]+) --> ([0-9:.-]+)", Pattern.MULTILINE);

    /** The hours can be missing. */
    private static final Pattern TIME = Pattern.compile("(?:(\\d+):)?(\\d{2}):(\\d{2})\\.(\\d{3})");

    private static final String BELOW_ZERO = "-";
    private static final String ZERO = "00:00.000";

    private WebVtt() {}

    /**
     * Adds the header, and drops cues that are over when the film starts. FFmpeg writes those if only a part of a film
     * is used.
     */
    static String forSegments(String subtitles, Duration start) {
        Stream<String> cues = BLANK_LINES.splitAsStream(subtitles.strip())
                .skip(1)
                .filter(cue -> !isOver(cue, start))
                .map(WebVtt::fromZero);
        return Stream.concat(Stream.of(HEADER), cues).collect(Collectors.joining(BLANK_LINE, "", "\n"));
    }

    private static boolean isOver(String cue, Duration start) {
        Matcher times = TIMES.matcher(cue);
        return times.find()
                && (times.group(2).contains(BELOW_ZERO) || timeOf(times.group(2)).compareTo(start) <= 0);
    }

    /** WebVTT has no times below zero. */
    private static String fromZero(String cue) {
        Matcher times = TIMES.matcher(cue);
        return times.find() && times.group(1).contains(BELOW_ZERO) ? ZERO + cue.substring(times.end(1)) : cue;
    }

    private static Duration timeOf(String text) {
        Matcher time = TIME.matcher(text);
        if (!time.matches()) {
            throw new IllegalArgumentException("FFmpeg wrote a time that WebVTT doesn't have: " + text);
        }
        long hours = time.group(1) == null ? 0 : Long.parseLong(time.group(1));
        return Duration.ofHours(hours)
                .plusMinutes(Long.parseLong(time.group(2)))
                .plusSeconds(Long.parseLong(time.group(3)))
                .plusMillis(Long.parseLong(time.group(4)));
    }
}
