package com.metopsis.core.internal.process;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Renders an argument vector as a copy-pasteable POSIX shell string, for logs only. */
public final class CommandLines {

  private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9_./:=+,@%^-]+");

  private CommandLines() {}

  public static String toDisplayString(List<String> commandLine) {
    return commandLine.stream().map(CommandLines::quote).collect(Collectors.joining(" "));
  }

  private static String quote(String arg) {
    if (!arg.isEmpty() && SAFE.matcher(arg).matches()) {
      return arg;
    }
    return "'" + arg.replace("'", "'\\''") + "'";
  }
}
