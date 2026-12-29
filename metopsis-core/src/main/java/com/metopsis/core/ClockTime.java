package com.metopsis.core;

import java.time.Duration;
import java.util.Locale;

/** Writes times as people do, such as {@code 9:58} or {@code 1:02:03.5}. */
final class ClockTime {

    private ClockTime() {}

    static String of(Duration time) {
        String seconds = String.format(Locale.ROOT, "%02d", time.toSecondsPart());
        String minutesAndSeconds = time.toHours() > 0
                ? String.format(Locale.ROOT, "%d:%02d:%s", time.toHours(), time.toMinutesPart(), seconds)
                : time.toMinutes() + ":" + seconds;
        int millis = time.toMillisPart();
        return millis == 0
                ? minutesAndSeconds : minutesAndSeconds
                        + String.format(Locale.ROOT, ".%03d", millis).replaceFirst("0+$", "");
    }
}
