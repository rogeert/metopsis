package com.metopsis.cli.service;

import com.metopsis.cli.protocol.Locations;
import java.nio.file.Path;
import java.util.function.Predicate;

/** Finds a name that isn't taken: {@code film.mp4}, {@code film-2.mp4}, {@code film-3.mp4} and so on. */
final class NumberedNames {

    private static final int FIRST_NUMBER = 2;
    private static final String SEPARATOR = "-";

    private NumberedNames() {}

    static Path firstFree(Path wanted, Predicate<Path> taken) {
        if (!taken.test(wanted)) {
            return wanted;
        }
        String name = wanted.getFileName().toString();
        String ending = Locations.endingOf(name).orElse("");
        String stem = name.substring(0, name.length() - ending.length());
        int number = FIRST_NUMBER;
        while (true) {
            Path candidate = wanted.resolveSibling(stem + SEPARATOR + number + ending);
            if (!taken.test(candidate)) {
                return candidate;
            }
            number++;
        }
    }
}
