package com.metopsis.cli.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** FFmpeg options as one line of text. Double quotes keep spaces together; a backslash is an ordinary character. */
final class OptionLine {

    private static final char QUOTE = '"';

    private OptionLine() {}

    /**
     * The separate arguments.
     *
     * @throws IllegalArgumentException if a quote isn't closed
     */
    static List<String> split(String text) {
        List<String> arguments = new ArrayList<>();
        StringBuilder argument = new StringBuilder();
        boolean isQuoted = false;
        boolean hasBegun = false;
        for (char c : text.toCharArray()) {
            if (c == QUOTE) {
                isQuoted = !isQuoted;
                hasBegun = true;
            } else if (c == ' ' && !isQuoted) {
                if (hasBegun) {
                    arguments.add(argument.toString());
                }
                argument.setLength(0);
                hasBegun = false;
            } else {
                argument.append(c);
                hasBegun = true;
            }
        }
        if (isQuoted) {
            throw new IllegalArgumentException("A quote isn't closed.");
        }
        if (hasBegun) {
            arguments.add(argument.toString());
        }
        return arguments;
    }

    static String join(List<String> arguments) {
        return arguments.stream()
                .map(argument -> argument.isEmpty() || argument.contains(" ") ? QUOTE + argument + QUOTE : argument)
                .collect(Collectors.joining(" "));
    }
}
