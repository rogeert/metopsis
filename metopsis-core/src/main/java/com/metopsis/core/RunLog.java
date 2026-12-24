package com.metopsis.core;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What ran and what FFmpeg wrote about it. Of a long log, only the first 100 and the last 400 lines are kept.
 *
 * <p>Logins and the values after a {@code ?} in addresses are replaced by {@code ***}, and so are the values of
 * {@code -headers}, {@code -cookies}, {@code -decryption_key}, {@code -encryption_key} and {@code -passphrase}. Other
 * secrets are not, such as a stream key in a path. Look at a log before you publish it.
 *
 * @param commandLine the executable and its arguments
 * @param lines oldest first
 */
public record RunLog(List<String> commandLine, List<LogLine> lines) {

    public RunLog {
        commandLine = List.copyOf(commandLine);
        lines = List.copyOf(lines);
    }

    /** The command line and all lines, ready to show or save. */
    @Override
    public String toString() {
        String command = commandLine.stream().map(RunLog::quoted).collect(Collectors.joining(" "));
        return Stream.concat(Stream.of(command), lines.stream().map(LogLine::toString))
                .collect(Collectors.joining("\n"));
    }

    /** For reading only: every shell has its own rules. */
    private static String quoted(String argument) {
        return argument.isEmpty() || argument.contains(" ") ? '"' + argument + '"' : argument;
    }
}
