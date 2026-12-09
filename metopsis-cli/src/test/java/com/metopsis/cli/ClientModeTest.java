package com.metopsis.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.TaskView;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/** Client mode without a server: contexts, server and token resolution, output formats. */
class ClientModeTest {

  @TempDir Path dir;

  private final ByteArrayOutputStream out = new ByteArrayOutputStream();
  private final ByteArrayOutputStream err = new ByteArrayOutputStream();
  private final Map<String, String> env = new HashMap<>();

  private int run(String... args) {
    env.putIfAbsent(CliConfig.ENV_CONFIG, dir.resolve("config.yaml").toString());
    PrintStream o = new PrintStream(out, true, StandardCharsets.UTF_8);
    PrintStream e = new PrintStream(err, true, StandardCharsets.UTF_8);
    CommandLine.IFactory defaults = CommandLine.defaultFactory();
    CommandLine.IFactory factory = new CommandLine.IFactory() {
      @Override
      public <K> K create(Class<K> type) throws Exception {
        K instance = defaults.create(type);
        if (instance instanceof RemoteCommand c) {
          c.out = o;
          c.err = e;
          c.env = env;
        } else if (instance instanceof ConfigCommand.Edit c) {
          c.out = o;
          c.err = e;
          c.env = env;
        }
        return instance;
      }
    };
    return Main.configure(new CommandLine(new MetopsisCommand(), factory)).setErr(new java.io.PrintWriter(e, true)).execute(args);
  }

  private String out() {
    return out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
  }

  private String err() {
    return err.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
  }

  @Test
  void contextsAreSavedSelectedListedAndDeleted() throws Exception {
    assertEquals(0, run("config", "set-context", "prod", "--server", "https://metopsis.example.com", "--token-env", "PROD_TOKEN"));
    assertEquals(0, run("config", "set-context", "local", "--server", "http://localhost:8080", "--use"));
    assertEquals("""
        current-context: local
        contexts:
          local:
            server: http://localhost:8080
          prod:
            server: https://metopsis.example.com
            token-env: PROD_TOKEN
        """, Files.readString(dir.resolve("config.yaml")).replace("\r\n", "\n"));

    out.reset();
    assertEquals(0, run("config", "get-contexts"));
    assertEquals("""
        CURRENT  NAME   SERVER                        TOKEN-ENV
        *        local  http://localhost:8080         -
                 prod   https://metopsis.example.com  PROD_TOKEN
        """, out());

    assertEquals(0, run("config", "use-context", "prod"));
    assertEquals(2, run("config", "use-context", "staging"));
    assertTrue(err().contains("no context 'staging'; known: [local, prod]"), err());
    assertEquals(0, run("config", "delete-context", "prod"));
    assertEquals(CliConfig.empty().withContext("local", new CliConfig.Context(URI.create("http://localhost:8080"), null)),
        CliConfig.load(dir.resolve("config.yaml")), "deleting the current context unselects it");
  }

  @Test
  void serverAndTokenResolution() {
    ServerOptions options = new ServerOptions();
    Path file = dir.resolve("config.yaml");
    env.put(CliConfig.ENV_CONFIG, file.toString());
    CliConfig.empty()
        .withContext("prod", new CliConfig.Context(URI.create("https://prod"), "PROD_TOKEN"))
        .withContext("dev", new CliConfig.Context(URI.create("http://dev"), null))
        .withCurrentContext("dev")
        .save(file);

    assertEquals(new ServerOptions.Target(URI.create("http://dev"), Optional.empty(), "context dev"), options.resolve(env));

    env.put(ServerOptions.ENV_SERVER, "http://from-env:8080");
    env.put(ServerOptions.ENV_TOKEN, "general");
    assertEquals(new ServerOptions.Target(URI.create("http://from-env:8080"), Optional.of("general"), "METOPSIS_SERVER"), options.resolve(env));

    options.context = "prod";
    CliProblem missing = assertThrows(CliProblem.class, () -> options.resolve(env));
    assertEquals(ExitCodes.ENVIRONMENT, missing.exitCode());
    assertEquals("the token variable PROD_TOKEN is not set", missing.getMessage());
    env.put("PROD_TOKEN", "secret");
    assertEquals(new ServerOptions.Target(URI.create("https://prod"), Optional.of("secret"), "context prod"), options.resolve(env));

    options.server = "http://flag";
    options.tokenEnv = "PROD_TOKEN";
    assertEquals(new ServerOptions.Target(URI.create("http://flag"), Optional.of("secret"), "--server"), options.resolve(env));
  }

  @Test
  void withoutAServerTheCommandSaysHowToConfigureOne() {
    assertEquals(2, run("jobs", "list"));
    assertEquals("metopsis: no server: pass --server URL, set METOPSIS_SERVER, or add one with 'metopsis config set-context NAME --server URL --use'\n", err());
    err.reset();
    assertEquals(2, run("pools", "--server", "ftp://nope"));
    assertEquals("metopsis: --server: 'ftp://nope' is not an http(s) URL with a host\n", err());
    err.reset();
    assertEquals(2, run("pools", "--server", "http:foo"));
    assertEquals("metopsis: --server: 'http:foo' is not an http(s) URL with a host\n", err());
  }

  @Test
  void aBrokenConfigFileIsReportedWithItsPath() throws Exception {
    Files.writeString(dir.resolve("config.yaml"), "contexts:\n  a:\n    server: http://a\n    tokn-env: X\n");
    assertEquals(2, run("jobs", "list"));
    assertEquals("metopsis: " + dir.resolve("config.yaml") + ": unknown key 'tokn-env' in contexts.a; expected one of [server, token-env]\n", err());
  }

  @Test
  void anUnreachableServerIsAnEnvironmentError() throws Exception {
    int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    assertEquals(3, run("pools", "--server", "http://127.0.0.1:" + port));
    assertTrue(err().startsWith("metopsis: Cannot reach the Metopsis server at http://127.0.0.1:" + port), err());
  }

  @Test
  void listingPassesTheCursorAndLogsPrefixOtherLoggers() throws Exception {
    var seen = new java.util.concurrent.atomic.AtomicReference<String>();
    var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/api/jobs", exchange -> {
      seen.set(exchange.getRequestURI().getRawQuery());
      byte[] body = "[]".getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
      exchange.close();
    });
    server.start();
    try {
      assertEquals(0, run("jobs", "list", "--server", "http://127.0.0.1:" + server.getAddress().getPort(), "--limit", "3", "--before", "abc"));
      assertEquals("limit=3&before=abc", seen.get());
    } finally {
      server.stop(0);
    }
    Instant at = Instant.EPOCH;
    assertEquals("frame=1", JobsCommand.Logs.text(new com.metopsis.api.LogLineView(1, at, 1, "info", "com.metopsis.ffmpeg", "frame=1")));
    assertEquals("[JobEngine] retrying", JobsCommand.Logs.text(new com.metopsis.api.LogLineView(2, at, 1, "info", "com.metopsis.jobs.JobEngine", "retrying")));
  }

  @Test
  void cancelNeedsExactlyOneTarget() {
    assertEquals(2, run("jobs", "cancel", "--server", "http://localhost:1"));
    assertEquals("metopsis: give a job ID or --group GROUP (one of them)\n", err());
  }

  static JobView job() {
    Instant t = Instant.parse("2026-12-06T10:00:00Z");
    return new JobView("a1", null, "clip", JobState.SUCCEEDED, 0, "default", Map.of(), 1, 1, List.of(), false, t, t, t, t, t.plusSeconds(75), null, null, "w1",
        null, null, new TaskView("ffmpeg", Map.of("arguments", List.of("-i", "my clip.mp4", "-y", "out.mp4"))), 5);
  }

  @Test
  void structuredOutputKeepsTheApiFieldsAndIsoDates() {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    PrintStream print = new PrintStream(bytes, true, StandardCharsets.UTF_8);
    OutputFormat.YAML.print(List.of(job()), print);
    String yaml = bytes.toString(StandardCharsets.UTF_8);
    assertTrue(yaml.contains("- id: a1\n  group: null\n  name: clip\n  status: SUCCEEDED\n"), yaml);
    assertTrue(yaml.contains("  finishedAt: '2026-12-06T10:01:15Z'\n") || yaml.contains("  finishedAt: 2026-12-06T10:01:15Z\n"), yaml);
    bytes.reset();
    OutputFormat.JSON.print(job(), print);
    assertTrue(bytes.toString(StandardCharsets.UTF_8).contains("\"finishedAt\" : \"2026-12-06T10:01:15Z\""), bytes.toString(StandardCharsets.UTF_8));
  }

  @Test
  void jobTablesAndDetails() {
    JobView job = job();
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    PrintStream print = new PrintStream(bytes, true, StandardCharsets.UTF_8);
    JobFormat.table(List.of(job), Instant.parse("2026-12-06T10:03:00Z"), print);
    assertEquals("""
        ID  NAME  GROUP  STATUS     PROGRESS  UPDATED
        a1  clip  -      SUCCEEDED  100%      3m
        """, bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n"));
    assertEquals("ffmpeg -i 'my clip.mp4' -y out.mp4", JobFormat.task(job));
    assertEquals("45s", JobFormat.age(Instant.EPOCH, Instant.EPOCH.plusSeconds(45)));
    assertEquals("47h", JobFormat.age(Instant.EPOCH, Instant.EPOCH.plusSeconds(47 * 3600)));
    assertEquals("2d", JobFormat.age(Instant.EPOCH, Instant.EPOCH.plusSeconds(48 * 3600)));
  }

  @Test
  void aTokenPassedAsAVariableNameIsNeitherEchoedNorStored() throws Exception {
    String token = "eyJhbGciOiJSUzI1NiJ9.e30.c2ln";
    assertEquals(2, run("pools", "--server", "http://localhost:1", "--token-env", token));
    assertEquals("metopsis: --token-env takes the name of an environment variable (letters, digits, _), not a token\n", err());
    assertEquals(2, run("config", "set-context", "x", "--server", "http://localhost:1", "--token-env", token));
    assertTrue(!err().contains(token) && !Files.exists(dir.resolve("config.yaml")), err());
  }

  @Test
  void unexpectedErrorsAreNotReportedAsFailedJobs() {
    env.put("BAD", "line\nbreak"); // an invalid header value: the HTTP client throws IllegalArgumentException
    assertEquals(ExitCodes.ENVIRONMENT, run("pools", "--server", "http://localhost:1", "--token-env", "BAD"));
    assertTrue(err().startsWith("metopsis: unexpected error: java.lang.IllegalArgumentException"), err());
  }

  @Test
  void apiErrorsMapToExitCodes() {
    assertEquals(ExitCodes.INVALID, RemoteCommand.exitCode(new com.metopsis.client.ApiException(404, null, null, List.of())));
    assertEquals(ExitCodes.INVALID, RemoteCommand.exitCode(new com.metopsis.client.ApiException(409, null, null, List.of())));
    assertEquals(ExitCodes.ENVIRONMENT, RemoteCommand.exitCode(new com.metopsis.client.ApiException(401, null, null, List.of())));
    assertEquals(ExitCodes.ENVIRONMENT, RemoteCommand.exitCode(new com.metopsis.client.ApiException(403, null, null, List.of())));
    assertEquals(ExitCodes.ENVIRONMENT, RemoteCommand.exitCode(new com.metopsis.client.ApiException(503, null, null, List.of())));
  }
}
