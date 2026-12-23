package com.metopsis.core;

import java.time.Duration;

/**
 * How FFmpeg gets to a time in a film.
 *
 * @param jump how far the input is skipped, which is fast
 * @param rest how much is then decoded and thrown away
 */
record Seek(Duration jump, Duration rest) {

    /** The older kind of MPEG file, such as {@code .mpg} and {@code .vob}. */
    private static final String MPEG_PROGRAM_STREAM = "mpeg";

    private static final Duration DISTANCE_IN_MPEG = Duration.ofSeconds(10);

    static Seek to(Duration time, MediaInfo film) {
        if (!isWrongIn(film)) {
            return new Seek(time, Duration.ZERO);
        }
        Duration jump = time.compareTo(DISTANCE_IN_MPEG) > 0 ? time.minus(DISTANCE_IN_MPEG) : Duration.ZERO;
        return new Seek(jump, time.minus(jump));
    }

    /** In MPEG files, FFmpeg jumps to a wrong place, up to some seconds too late. */
    static boolean isWrongIn(MediaInfo film) {
        return film.mayBe(Container.MPEG_TS) || film.formatName().equals(MPEG_PROGRAM_STREAM);
    }

    Input in(Input input) {
        return jump.isZero() ? input : input.startAt(jump);
    }

    /** With what comes before the time too, so that {@link SteadyPicture} knows which picture is still shown. */
    Input inWithEarlierPictures(Input input) {
        return jump.isZero() ? input : in(input).option(Flag.KEEP_EARLIER.text());
    }

    Output in(Output output) {
        return rest.isZero() ? output : output.option(Flag.START.text(), Arguments.seconds(rest));
    }
}
