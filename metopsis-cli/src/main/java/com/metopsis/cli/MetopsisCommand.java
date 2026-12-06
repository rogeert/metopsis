package com.metopsis.cli;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
    name = "metopsis",
    mixinStandardHelpOptions = true,
    versionProvider = MetopsisCommand.Version.class,
    description = "Media processing with FFmpeg: run job files, inspect media.",
    subcommands = {RunCommand.class, ValidateCommand.class, ProbeCommand.class},
    footer = {
      "",
      "Exit codes: 0 ok, 1 jobs failed, 2 invalid input, 3 environment (FFmpeg, files), 130 interrupted.",
      "FFmpeg is located via -Dmetopsis.ffmpeg.home, METOPSIS_FFMPEG_HOME or the PATH."
    })
final class MetopsisCommand implements Callable<Integer> {

  @Override
  public Integer call() {
    new CommandLine(this).usage(System.err);
    return ExitCodes.INVALID;
  }

  static final class Version implements CommandLine.IVersionProvider {
    @Override
    public String[] getVersion() throws IOException {
      Properties p = new Properties();
      try (InputStream in = Version.class.getResourceAsStream("/com/metopsis/cli/version.properties")) {
        if (in != null) {
          p.load(in);
        }
      }
      return new String[] {
        "metopsis " + p.getProperty("version", "dev"),
        "Java " + Runtime.version() + " (" + System.getProperty("java.vendor") + ")"
      };
    }
  }
}
