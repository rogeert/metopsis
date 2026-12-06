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
    int exit = new CommandLine(new MetopsisCommand()).setCaseInsensitiveEnumValuesAllowed(true).execute(args);
    System.exit(exit);
  }
}
