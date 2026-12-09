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
    name = "validate",
    mixinStandardHelpOptions = true,
    description = "Check a job file: syntax, references, inputs, FFmpeg capabilities. Prints what would run.")
final class ValidateCommand implements Callable<Integer> {

  @Option(names = {"-f", "--file"}, required = true, paramLabel = "FILE", description = "Job file (YAML)")
  Path file;

  @Option(names = "--set", paramLabel = "NAME=VALUE", description = "Set or override a variable")
  Map<String, String> variables = new LinkedHashMap<>();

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
    loaded.compilation().ifPresent(c -> {
      JobFiles.describe(c, out);
      out.println(file.getFileName() + " is valid.");
    });
    return loaded.exitCode();
  }
}
