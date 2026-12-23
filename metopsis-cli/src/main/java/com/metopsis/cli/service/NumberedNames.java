package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Locations;
import java.nio.file.Path;

/** Finds a name that isn't taken: {@code film.mp4}, {@code film-2.mp4}, {@code film-3.mp4} and so on. */
final class NumberedNames {

    private static final int FIRST_NUMBER = 2;
    private static final String SEPARATOR = "-";

    private NumberedNames() {}

    /** Whether a name can't be used. */
    interface Taken<E extends Exception> {

        boolean test(Path name) throws E;
    }

    static <E extends Exception> Path firstFree(Path wanted, Taken<E> taken) throws E {
        Path candidate = wanted;
        for (int number = FIRST_NUMBER; taken.test(candidate); number++) {
            candidate = numbered(wanted, number);
        }
        return candidate;
    }

    /** The name that comes next if this one is taken. */
    static Path second(Path wanted) {
        return numbered(wanted, FIRST_NUMBER);
    }

    private static Path numbered(Path wanted, int number) {
        String name = wanted.getFileName().toString();
        String ending = Locations.endingOf(name).orElse("");
        String stem = name.substring(0, name.length() - ending.length());
        return wanted.resolveSibling(stem + SEPARATOR + number + ending);
    }
}
