package com.metopsis.cli;

import java.util.Objects;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
    name = "metopsis",
    mixinStandardHelpOptions = true,
    versionProvider = MetopsisCommand.Version.class,
    description = "Media processing with FFmpeg: run job files locally, inspect media, or drive a Metopsis server.",
    subcommands = {RunCommand.class, ValidateCommand.class, ProbeCommand.class, JobsCommand.class, PoolsCommand.class, ConfigCommand.class},
    footer = {
      "",
      "Exit codes: 0 ok, 1 jobs failed, 2 invalid input, 3 environment (FFmpeg, files, server, credentials), 130 interrupted.",
      "FFmpeg is located via -Dmetopsis.ffmpeg.home, METOPSIS_FFMPEG_HOME or the PATH."
    })
final class MetopsisCommand implements Callable<Integer> {

  @Override
  public Integer call() {
    new CommandLine(this).usage(System.err);
    return ExitCodes.INVALID;
  }

  /** The version comes from the jar manifest; "dev" when running from classes (IDE, tests). */
  static final class Version implements CommandLine.IVersionProvider {
    @Override
    public String[] getVersion() {
      String version = Objects.requireNonNullElse(MetopsisCommand.class.getPackage().getImplementationVersion(), "dev");
      return new String[] {
        "metopsis " + version,
        "Java " + Runtime.version() + " (" + System.getProperty("java.vendor") + ")"
      };
    }
  }
}
