package com.metopsis.core;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * A chapter of a media file.
 *
 * <p>A minor version may add components, so the constructor and record patterns can change; the accessors stay.
 *
 * @param start where it starts
 * @param end where it ends
 * @param title its title, if the file has one
 */
public record Chapter(Duration start, Duration end, Optional<String> title) {

    /** Checks that nothing is null. */
    public Chapter {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        Objects.requireNonNull(title, "title");
    }
}
