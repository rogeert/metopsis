package com.metopsis.cli;

import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import picocli.CommandLine.Option;

/**
 * Which server a client command talks to, and with which token.
 *
 * <p>Server: {@code --server}, then {@code --context}, then {@code $METOPSIS_SERVER}, then the
 * config's current context. Token: {@code --token-env}, then the context's {@code token-env},
 * then {@code $METOPSIS_TOKEN}. Tokens only come from environment variables: a token on the
 * command line would show in the process list and the shell history.
 */
final class ServerOptions {

  static final String ENV_SERVER = "METOPSIS_SERVER";
  static final String ENV_TOKEN = "METOPSIS_TOKEN";

  @Option(names = "--server", paramLabel = "URL", description = "Server URL (default: $METOPSIS_SERVER, then the current context)")
  String server;

  @Option(names = "--context", paramLabel = "NAME", description = "Use this context of the config file")
  String context;

  @Option(
      names = "--token-env",
      paramLabel = "VAR",
      description = "Environment variable holding the bearer token (default: the context's, then METOPSIS_TOKEN)")
  String tokenEnv;

  /** @param origin where the server came from, for messages */
  record Target(URI server, Optional<String> token, String origin) {}

  Target resolve(Map<String, String> env) {
    Path file = CliConfig.location(env);
    if (server != null) {
      return new Target(url(server, "--server"), token(env, null), "--server");
    }
    if (context != null) {
      return fromContext(env, CliConfig.load(file), context, file);
    }
    String fromEnv = env.get(ENV_SERVER);
    if (fromEnv != null && !fromEnv.isBlank()) {
      return new Target(url(fromEnv, ENV_SERVER), token(env, null), ENV_SERVER);
    }
    CliConfig config = CliConfig.load(file);
    if (config.currentContext() != null) {
      return fromContext(env, config, config.currentContext(), file);
    }
    throw new CliProblem(
        ExitCodes.INVALID,
        "no server: pass --server URL, set " + ENV_SERVER + ", or add one with 'metopsis config set-context NAME --server URL --use'");
  }

  private Target fromContext(Map<String, String> env, CliConfig config, String name, Path file) {
    CliConfig.Context c = config.contexts().get(name);
    if (c == null) {
      throw new CliProblem(
          ExitCodes.INVALID, "no context '" + name + "' in " + file + (config.contexts().isEmpty() ? "" : "; known: " + config.contexts().keySet()));
    }
    return new Target(c.server(), token(env, c.tokenEnv()), "context " + name);
  }

  private Optional<String> token(Map<String, String> env, String contextTokenEnv) {
    if (tokenEnv != null) {
      checkVariableName(tokenEnv, "--token-env");
    }
    String variable = tokenEnv != null ? tokenEnv : contextTokenEnv;
    if (variable == null) {
      return Optional.ofNullable(env.get(ENV_TOKEN)).filter(t -> !t.isBlank());
    }
    String token = env.get(variable);
    if (token == null || token.isBlank()) {
      throw new CliProblem(ExitCodes.ENVIRONMENT, "the token variable " + variable + " is not set");
    }
    return Optional.of(token);
  }

  private static final Pattern VARIABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

  /**
   * A token passed by mistake where a variable name belongs must not be echoed (CI logs) nor
   * stored (config file).
   */
  static void checkVariableName(String name, String origin) {
    if (!VARIABLE.matcher(name).matches()) {
      throw new CliProblem(ExitCodes.INVALID, origin + " takes the name of an environment variable (letters, digits, _), not a token");
    }
  }

  static URI url(String value, String origin) {
    try {
      URI uri = URI.create(value.strip());
      if (("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) && uri.getHost() != null) {
        return uri;
      }
    } catch (IllegalArgumentException e) {
      // reported below
    }
    throw new CliProblem(ExitCodes.INVALID, origin + ": '" + value + "' is not an http(s) URL with a host");
  }
}
