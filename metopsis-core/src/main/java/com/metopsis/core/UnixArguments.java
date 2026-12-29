package com.metopsis.core;

import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.util.List;

/**
 * Refuses arguments that Java would change on their way to a process. Outside Windows, it writes them in the encoding
 * of the locale, with a question mark for each character that this doesn't have.
 */
final class UnixArguments {

    /** What Java writes arguments and names of files in. */
    private static final String ENCODING_PROPERTY = "sun.jnu.encoding";

    private UnixArguments() {}

    /**
     * Changes nothing.
     *
     * @throws IllegalArgumentException if an argument would not arrive as it is
     */
    static List<String> check(List<String> commandLine) {
        if (!WindowsArguments.isWindows()) {
            check(commandLine, Charset.forName(System.getProperty(ENCODING_PROPERTY), Charset.defaultCharset()));
        }
        return commandLine;
    }

    /** Names only the character, because the argument can be a secret. */
    static void check(List<String> commandLine, Charset encoding) {
        CharsetEncoder encoder = encoding.newEncoder();
        commandLine.stream().filter(argument -> !encoder.canEncode(argument)).findFirst().ifPresent(argument -> {
            String character = argument.codePoints().mapToObj(Character::toString)
                    .filter(one -> !encoder.canEncode(one)).findFirst().orElse("");
            throw new IllegalArgumentException("The character \"" + character + "\" can't be passed on to FFmpeg,"
                    + " because the locale of this program uses"
                    + " " + encoding + ". Start the program with a UTF-8 locale, such"
                    + " as with the environment variable LC_ALL=C.UTF-8.");
        });
    }
}
