package com.metopsis.cli;

import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(
    name = "config",
    mixinStandardHelpOptions = true,
    description = "Named servers (contexts) in ~/.config/metopsis/config.yaml, or $METOPSIS_CONFIG.",
    subcommands = {ConfigCommand.SetContext.class, ConfigCommand.UseContext.class, ConfigCommand.GetContexts.class, ConfigCommand.DeleteContext.class})
final class ConfigCommand implements Callable<Integer> {

  @Override
  public Integer call() {
    new CommandLine(this).usage(System.err);
    return ExitCodes.INVALID;
  }

  /** Reads the config, applies a change, maps problems to exit codes. */
  abstract static class Edit implements Callable<Integer> {

    PrintStream out = System.out;
    PrintStream err = System.err;
    Map<String, String> env = System.getenv();

    abstract void run(Path file, CliConfig config);

    @Override
    public final Integer call() {
      try {
        Path file = CliConfig.location(env);
        run(file, CliConfig.load(file));
        return ExitCodes.OK;
      } catch (CliProblem e) {
        err.println("metopsis: " + e.getMessage());
        return e.exitCode();
      } catch (CliConfig.InvalidConfigException e) {
        err.println("metopsis: " + e.getMessage());
        return ExitCodes.INVALID;
      } catch (UncheckedIOException e) {
        err.println("metopsis: " + e.getCause().getMessage());
        return ExitCodes.ENVIRONMENT;
      }
    }
  }

  @Command(name = "set-context", mixinStandardHelpOptions = true, description = "Add or replace a context.")
  static final class SetContext extends Edit {

    @Parameters(paramLabel = "NAME")
    String name;

    @Option(names = "--server", required = true, paramLabel = "URL", description = "Server URL, e.g. http://localhost:8080")
    String server;

    @Option(names = "--token-env", paramLabel = "VAR", description = "Environment variable holding the bearer token (oidc servers)")
    String tokenEnv;

    @Option(names = "--use", description = "Also make it the current context")
    boolean use;

    @Override
    void run(Path file, CliConfig config) {
      if (tokenEnv != null) {
        ServerOptions.checkVariableName(tokenEnv, "--token-env");
      }
      CliConfig updated = config.withContext(name, new CliConfig.Context(ServerOptions.url(server, "--server"), tokenEnv));
      if (use) {
        updated = updated.withCurrentContext(name);
      }
      updated.save(file);
      out.println("Context " + name + " saved in " + file + (use ? " and selected." : "."));
    }
  }

  @Command(name = "use-context", mixinStandardHelpOptions = true, description = "Select the context used by default.")
  static final class UseContext extends Edit {

    @Parameters(paramLabel = "NAME")
    String name;

    @Override
    void run(Path file, CliConfig config) {
      if (!config.contexts().containsKey(name)) {
        throw new CliProblem(ExitCodes.INVALID, "no context '" + name + "'; known: " + new TreeMap<>(config.contexts()).keySet());
      }
      config.withCurrentContext(name).save(file);
      out.println("Using context " + name + ".");
    }
  }

  @Command(name = "get-contexts", mixinStandardHelpOptions = true, description = "List the contexts; * marks the current one.")
  static final class GetContexts extends Edit {

    @Override
    void run(Path file, CliConfig config) {
      if (config.contexts().isEmpty()) {
        out.println("No contexts in " + file + ". Add one with 'metopsis config set-context NAME --server URL --use'.");
        return;
      }
      Table table = new Table("CURRENT", "NAME", "SERVER", "TOKEN-ENV");
      new TreeMap<>(config.contexts()).forEach((name, c) ->
          table.add(name.equals(config.currentContext()) ? "*" : "", name, c.server().toString(), c.tokenEnv() == null ? "-" : c.tokenEnv()));
      table.print(out);
    }
  }

  @Command(name = "delete-context", mixinStandardHelpOptions = true, description = "Remove a context.")
  static final class DeleteContext extends Edit {

    @Parameters(paramLabel = "NAME")
    String name;

    @Override
    void run(Path file, CliConfig config) {
      if (!config.contexts().containsKey(name)) {
        throw new CliProblem(ExitCodes.INVALID, "no context '" + name + "'");
      }
      config.withoutContext(name).save(file);
      out.println("Context " + name + " deleted.");
    }
  }
}
