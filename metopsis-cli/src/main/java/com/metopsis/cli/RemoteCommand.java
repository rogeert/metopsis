package com.metopsis.cli;

import com.metopsis.api.ProblemView;
import com.metopsis.client.ApiException;
import com.metopsis.client.MetopsisClient;
import com.metopsis.client.ServerUnreachableException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.Callable;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/**
 * A command that talks to a Metopsis server. Every failure becomes one line on stderr (plus the
 * job file's problems) and an exit code: 2 for a wrong request, 3 for the setup (server
 * unreachable, credentials, server errors).
 */
abstract class RemoteCommand implements Callable<Integer> {

  @Mixin ServerOptions serverOptions = new ServerOptions();

  @Option(names = {"-o", "--output"}, paramLabel = "FORMAT", description = "table (default), json or yaml")
  OutputFormat output = OutputFormat.TABLE;

  PrintStream out = System.out;
  PrintStream err = System.err;
  Map<String, String> env = System.getenv();
  Clock clock = Clock.systemUTC();

  abstract int run(MetopsisClient client) throws InterruptedException;

  @Override
  public final Integer call() {
    try {
      ServerOptions.Target target = serverOptions.resolve(env);
      try (MetopsisClient client = MetopsisClient.builder(target.server()).bearerToken(target.token().orElse(null)).build()) {
        return run(client);
      }
    } catch (CliProblem e) {
      err.println("metopsis: " + e.getMessage());
      return e.exitCode();
    } catch (CliConfig.InvalidConfigException e) {
      err.println("metopsis: " + e.getMessage());
      return ExitCodes.INVALID;
    } catch (ApiException e) {
      err.println("metopsis: " + e.getMessage());
      for (ProblemView p : e.problems()) {
        err.println("  " + p.path() + ": " + p.message());
      }
      return exitCode(e);
    } catch (ServerUnreachableException e) {
      err.println("metopsis: " + e.getMessage());
      return ExitCodes.ENVIRONMENT;
    } catch (UncheckedIOException e) {
      err.println("metopsis: " + e.getCause().getMessage());
      return ExitCodes.ENVIRONMENT;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return ExitCodes.INTERRUPTED;
    }
  }

  static int exitCode(ApiException e) {
    return switch (e.status()) {
      case 401, 403 -> ExitCodes.ENVIRONMENT;
      default -> e.status() >= 500 ? ExitCodes.ENVIRONMENT : ExitCodes.INVALID;
    };
  }

  boolean structured() {
    return output != OutputFormat.TABLE;
  }
}
