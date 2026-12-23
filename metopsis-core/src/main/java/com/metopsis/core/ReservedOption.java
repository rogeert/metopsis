package com.metopsis.core;

import java.util.Arrays;
import java.util.Optional;
import java.util.Set;

/** Options that callers must not pass, because Metopsis sets them itself. */
enum ReservedOption {
    OVERWRITE(
            "Call overwrite() on the command to replace existing files; without it they are kept.",
            Flag.REPLACE_OUTPUT,
            Flag.KEEP_OUTPUT),
    PROGRESS("Pass a listener to run or start to follow progress.", Flag.PROGRESS, Flag.STATS, Flag.NO_STATS),
    LOG_LEVEL("Metopsis reads FFmpeg's log; the errors are in the result.", Flag.LOG_LEVEL, Flag.LOG_LEVEL_SHORT),
    STANDARD_INPUT("Metopsis uses stdin to stop FFmpeg.", Flag.READ_STDIN, Flag.IGNORE_STDIN);

    private static final char SPECIFIER_SEPARATOR = ':';

    private final String advice;
    private final Set<Flag> flags;

    ReservedOption(String advice, Flag... flags) {
        this.advice = advice;
        this.flags = Set.of(flags);
    }

    String advice() {
        return advice;
    }

    /** FFmpeg reads an option name only up to the first colon, so {@code -y:v} is {@code -y}. */
    static Optional<ReservedOption> of(String argument) {
        int separator = argument.indexOf(SPECIFIER_SEPARATOR);
        String name = separator < 0 ? argument : argument.substring(0, separator);
        return Arrays.stream(values())
                .filter(option -> option.flags.stream().anyMatch(flag -> flag.text().equals(name)))
                .findFirst();
    }
}
