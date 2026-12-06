package com.metopsis.cli;

import com.metopsis.core.MetopsisException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.exceptions.YamlEngineException;

/**
 * Named servers ("contexts"), kubectl style, in {@code ~/.config/metopsis/config.yaml} or {@code
 * $METOPSIS_CONFIG}:
 *
 * <pre>{@code
 * current-context: prod
 * contexts:
 *   prod:
 *     server: https://metopsis.example.com
 *     token-env: METOPSIS_PROD_TOKEN
 * }</pre>
 *
 * <p>Tokens are never stored: a context names the environment variable that holds one.
 *
 * @param currentContext null if none is selected
 */
record CliConfig(String currentContext, Map<String, Context> contexts) {

  static final String ENV_CONFIG = "METOPSIS_CONFIG";

  /** @param tokenEnv environment variable holding the bearer token; null if the server is open */
  record Context(URI server, String tokenEnv) {
    Context {
      Objects.requireNonNull(server, "server");
    }
  }

  /** A config file that cannot be read or makes no sense. */
  static final class InvalidConfigException extends MetopsisException {
    InvalidConfigException(Path file, String problem) {
      super(file + ": " + problem);
    }
  }

  CliConfig {
    contexts = Map.copyOf(contexts);
    if (currentContext != null && !contexts.containsKey(currentContext)) {
      throw new IllegalArgumentException("current context '" + currentContext + "' is not defined");
    }
  }

  static CliConfig empty() {
    return new CliConfig(null, Map.of());
  }

  static Path location(Map<String, String> env) {
    String explicit = env.get(ENV_CONFIG);
    if (explicit != null && !explicit.isBlank()) {
      return Path.of(explicit);
    }
    return Path.of(System.getProperty("user.home"), ".config", "metopsis", "config.yaml");
  }

  /** The file's configuration; empty if it does not exist. */
  static CliConfig load(Path file) {
    if (!Files.exists(file)) {
      return empty();
    }
    Object root;
    try {
      root = new Load(LoadSettings.builder().build()).loadFromString(Files.readString(file));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (YamlEngineException e) {
      throw new InvalidConfigException(file, "not valid YAML: " + e.getMessage());
    }
    if (root == null) {
      return empty();
    }
    Map<?, ?> top = map(file, root, "the file");
    keys(file, top, Set.of("current-context", "contexts"), "the file");
    Map<String, Context> contexts = new LinkedHashMap<>();
    if (top.get("contexts") != null) {
      for (Map.Entry<?, ?> e : map(file, top.get("contexts"), "contexts").entrySet()) {
        String name = String.valueOf(e.getKey());
        Map<?, ?> c = map(file, e.getValue(), "contexts." + name);
        keys(file, c, Set.of("server", "token-env"), "contexts." + name);
        if (!(c.get("server") instanceof String server) || server.isBlank()) {
          throw new InvalidConfigException(file, "contexts." + name + ".server is required");
        }
        Object tokenEnv = c.get("token-env");
        if (tokenEnv != null && !String.valueOf(tokenEnv).matches("[A-Za-z_][A-Za-z0-9_]*")) {
          // not echoed: it may be a token pasted in the wrong place
          throw new InvalidConfigException(file, "contexts." + name + ".token-env must name an environment variable (letters, digits, _)");
        }
        contexts.put(name, new Context(serverUri(file, name, server), tokenEnv == null ? null : String.valueOf(tokenEnv)));
      }
    }
    Object current = top.get("current-context");
    if (current != null && !contexts.containsKey(String.valueOf(current))) {
      throw new InvalidConfigException(file, "current-context '" + current + "' is not one of " + contexts.keySet());
    }
    return new CliConfig(current == null ? null : String.valueOf(current), contexts);
  }

  void save(Path file) {
    Map<String, Object> root = new LinkedHashMap<>();
    if (currentContext != null) {
      root.put("current-context", currentContext);
    }
    Map<String, Object> all = new LinkedHashMap<>();
    new TreeMap<>(contexts).forEach((name, c) -> {
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("server", c.server().toString());
      if (c.tokenEnv() != null) {
        entry.put("token-env", c.tokenEnv());
      }
      all.put(name, entry);
    });
    root.put("contexts", all);
    String yaml = new Dump(DumpSettings.builder().setDefaultFlowStyle(FlowStyle.BLOCK).build()).dumpToString(root);
    try {
      Files.createDirectories(file.toAbsolutePath().getParent());
      Files.writeString(file, yaml);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  CliConfig withContext(String name, Context context) {
    Map<String, Context> more = new LinkedHashMap<>(contexts);
    more.put(name, context);
    return new CliConfig(currentContext, more);
  }

  CliConfig withoutContext(String name) {
    Map<String, Context> fewer = new LinkedHashMap<>(contexts);
    fewer.remove(name);
    return new CliConfig(name.equals(currentContext) ? null : currentContext, fewer);
  }

  CliConfig withCurrentContext(String name) {
    return new CliConfig(name, contexts);
  }

  static URI serverUri(Path file, String context, String server) {
    try {
      URI uri = URI.create(server.strip());
      if ((!"http".equals(uri.getScheme()) && !"https".equals(uri.getScheme())) || uri.getHost() == null) {
        throw new IllegalArgumentException("not an http(s) URL");
      }
      return uri;
    } catch (IllegalArgumentException e) {
      throw new InvalidConfigException(file, "contexts." + context + ".server '" + server + "' is not an http(s) URL");
    }
  }

  private static Map<?, ?> map(Path file, Object value, String where) {
    if (value instanceof Map<?, ?> m) {
      return m;
    }
    throw new InvalidConfigException(file, where + " must be a mapping");
  }

  private static void keys(Path file, Map<?, ?> map, Set<String> allowed, String where) {
    for (Object key : map.keySet()) {
      if (!allowed.contains(String.valueOf(key))) {
        throw new InvalidConfigException(file, "unknown key '" + key + "' in " + where + "; expected one of " + new TreeSet<>(allowed));
      }
    }
  }
}
