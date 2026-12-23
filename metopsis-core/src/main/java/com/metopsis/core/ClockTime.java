package com.metopsis.core;

import java.time.Duration;

/** Writes times as people do, such as {@code 9:58} or {@code 1:02:03.5}. */
final class ClockTime {

    private ClockTime() {}

    static String of(Duration time) {
        String seconds = "%02d".formatted(time.toSecondsPart());
        String minutesAndSeconds = time.toHours() > 0
                ? "%d:%02d:%s".formatted(time.toHours(), time.toMinutesPart(), seconds)
                : time.toMinutes() + ":" + seconds;
        int millis = time.toMillisPart();
        return millis == 0
                ? minutesAndSeconds : minutesAndSeconds + ".%03d".formatted(millis).replaceFirst("0+$", "");
    }
}
