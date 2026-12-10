package com.metopsis.cli;

import java.util.Arrays;
import java.util.List;
import picocli.CommandLine;

/** Entry point of the {@code metopsis} command. */
public final class Main {

  private Main() {}

  public static void main(String[] args) {
    // Must happen before anything touches SLF4J: logback.xml reads this property.
    List<String> list = Arrays.asList(args);
    if (list.contains("-v") || list.contains("--verbose")) {
      System.setProperty("metopsis.log", "DEBUG");
    }
    int exit = configure(new CommandLine(new MetopsisCommand())).execute(args);
    System.exit(exit);
  }

  /**
   * Shared by tests. An exception no command handled is a bug, not a failed job: picocli would
   * exit 1, which scripts read as "jobs failed", so it maps to 3 with one line (the stack trace
   * with {@code -v}).
   */
  static CommandLine configure(CommandLine commandLine) {
    return commandLine
        .setCaseInsensitiveEnumValuesAllowed(true)
        .setExecutionExceptionHandler((e, cmd, parsed) -> {
          cmd.getErr().println("metopsis: unexpected error: " + e);
          if (parsed.originalArgs().contains("-v") || parsed.originalArgs().contains("--verbose")) {
            e.printStackTrace(cmd.getErr());
          }
          cmd.getErr().flush();
          return ExitCodes.ENVIRONMENT;
        });
  }
}
