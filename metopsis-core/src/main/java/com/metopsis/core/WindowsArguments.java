package com.metopsis.core;

import java.util.List;
import java.util.Locale;

/**
 * Makes arguments with double quotes arrive unchanged on Windows, where Java joins all arguments into one line and
 * doesn't escape quotes inside them.
 */
final class WindowsArguments {

    static final String EXECUTABLE_EXTENSION = ".exe";

    /** Java's own switch. When it is {@code false}, Java escapes quotes itself and refuses escaped ones. */
    private static final String LENIENT_MODE_PROPERTY = "jdk.lang.Process.allowAmbiguousCommands";

    private static final String STRICT = "false";

    private static final String SYSTEM_NAME_PROPERTY = "os.name";
    private static final String WINDOWS = "windows";

    /** The most that Windows accepts for a whole command line, without the character that ends it. */
    private static final int LONGEST_COMMAND_LINE = 32_766;

    private static final char QUOTE = '"';
    private static final char BACKSLASH = '\\';

    private WindowsArguments() {}

    /** Changes nothing on other systems. */
    static List<String> prepare(List<String> commandLine) {
        if (!isWindows()) {
            return commandLine;
        }
        boolean strict = STRICT.equalsIgnoreCase(System.getProperty(LENIENT_MODE_PROPERTY));
        List<String> prepared = commandLine.stream()
                .map(argument -> strict ? requireSafe(argument) : escape(argument))
                .toList();
        requireShortEnough(prepared);
        return prepared;
    }

    private static void requireShortEnough(List<String> commandLine) {
        // Each argument is followed by a space or the end, and Java puts quotes around those with spaces.
        int length = commandLine.stream()
                .mapToInt(argument -> argument.length() + (needsQuotes(argument) ? 2 : 0) + 1)
                .sum() - 1;
        if (length > LONGEST_COMMAND_LINE) {
            throw new IllegalArgumentException("The command has " + length + " characters, but Windows accepts at most "
                    + LONGEST_COMMAND_LINE + ". Put long parts in a file, such as a filter script or a concat list.");
        }
    }

    private static boolean needsQuotes(String argument) {
        return argument.isEmpty() || argument.charAt(0) != QUOTE && argument.chars().anyMatch(Character::isWhitespace);
    }

    static boolean isWindows() {
        return System.getProperty(SYSTEM_NAME_PROPERTY, "").toLowerCase(Locale.ROOT).startsWith(WINDOWS);
    }

    /** The one case that strict mode gets wrong: Java takes the outer quotes for its own and drops them. */
    private static String requireSafe(String argument) {
        boolean quoted = argument.length() > 1
                && argument.charAt(0) == QUOTE
                && argument.charAt(argument.length() - 1) == QUOTE;
        if (quoted) {
            throw new IllegalArgumentException("Windows can't pass on the argument " + argument + " while -D"
                    + LENIENT_MODE_PROPERTY + "=false is set. Remove its outer quotes, or that setting.");
        }
        return argument;
    }

    /**
     * Windows programs read {@code \"} as a quote, and backslashes before a quote in pairs. The outer quotes tell Java
     * to leave the argument as it is.
     */
    static String escape(String argument) {
        if (argument.indexOf(QUOTE) < 0) {
            return argument;
        }
        StringBuilder escaped = new StringBuilder().append(QUOTE);
        int backslashes = 0;
        for (char c : argument.toCharArray()) {
            if (c == QUOTE) {
                escaped.repeat(BACKSLASH, backslashes + 1);
            }
            backslashes = c == BACKSLASH ? backslashes + 1 : 0;
            escaped.append(c);
        }
        return escaped.repeat(BACKSLASH, backslashes).append(QUOTE).toString();
    }
}
