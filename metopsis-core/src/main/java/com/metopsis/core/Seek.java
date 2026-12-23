package com.metopsis.core;

import java.time.Duration;

/**
 * How FFmpeg gets to a time in a film.
 *
 * @param jump how far the input is skipped, which is fast
 * @param rest how much is then decoded and thrown away
 */
record Seek(Duration jump, Duration rest) {

    /** In MPEG-TS, FFmpeg jumps to a wrong place, up to some seconds too late. */
    private static final Duration DISTANCE_IN_MPEG_TS = Duration.ofSeconds(10);

    static Seek to(Duration time, MediaInfo film) {
        if (!film.mayBe(Container.MPEG_TS)) {
            return new Seek(time, Duration.ZERO);
        }
        Duration jump = time.compareTo(DISTANCE_IN_MPEG_TS) > 0 ? time.minus(DISTANCE_IN_MPEG_TS) : Duration.ZERO;
        return new Seek(jump, time.minus(jump));
    }

    Input in(Input input) {
        return jump.isZero() ? input : input.startAt(jump);
    }

    Output in(Output output) {
        return rest.isZero() ? output : output.option(Flag.START.text(), Arguments.seconds(rest));
    }
}
