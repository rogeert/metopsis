package com.metopsis.cli;

import com.metopsis.core.MetopsisException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(
    name = "run",
    mixinStandardHelpOptions = true,
    description = {
      "Run a job file locally: the job engine runs inside this process and stops with it.",
      "Ctrl+C cancels running jobs (FFmpeg finalizes its outputs) and exits with 130."
    })
final class RunCommand implements Callable<Integer> {

  @Option(names = {"-f", "--file"}, required = true, paramLabel = "FILE", description = "Job file (YAML)")
  Path file;

  @Option(names = "--set", paramLabel = "NAME=VALUE", description = "Set or override a variable")
  Map<String, String> variables = new LinkedHashMap<>();

  @Option(
      names = "--pool",
      paramLabel = "NAME=PERMITS",
      description = "Size a resource pool, e.g. --pool cpu=2 --pool nvenc=3. Pools used by the file but not configured get 1 permit.")
  Map<String, Integer> pools = new LinkedHashMap<>();

  @Option(names = "--dry-run", description = "Validate and print what would run, then exit")
  boolean dryRun;

  @Option(names = "--plain", description = "Line-by-line output even on a terminal")
  boolean plain;

  @Option(names = {"-q", "--quiet"}, description = "Only print failures and the summary")
  boolean quiet;

  @Option(
      names = "--key-store",
      paramLabel = "DIR",
      description = "Where content keys of encrypted packages (encryption: aes-128) go; keep it outside any served folder")
  Path keyStore;

  @Option(names = {"-v", "--verbose"}, description = "Debug logging")
  boolean verbose;

  PrintStream out = System.out;
  PrintStream err = System.err;

  @Override
  public Integer call() throws InterruptedException {
    Environment env;
    try {
      env = Environment.locate();
    } catch (MetopsisException e) {
      err.println("metopsis: " + e.getMessage());
      return ExitCodes.ENVIRONMENT;
    }
    JobFiles.Loaded loaded = JobFiles.load(file, variables, Optional.ofNullable(keyStore), env, err);
    if (loaded.compilation().isEmpty()) {
      return loaded.exitCode();
    }
    if (dryRun) {
      JobFiles.describe(loaded.compilation().get(), out);
      return ExitCodes.OK;
    }
    boolean live = !plain && !quiet && System.console() != null && !"dumb".equals(System.getenv("TERM"));
    ProgressView view = new ProgressView(out, live ? ProgressView.Mode.LIVE : quiet ? ProgressView.Mode.QUIET : ProgressView.Mode.LINES);
    return new BatchRunner(env, pools, view, err).run(loaded.compilation().get());
  }
}
