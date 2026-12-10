package com.metopsis.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.testing.TestMedia;
import com.metopsis.server.MetopsisServerApplication;
import com.metopsis.server.api.view.JobState;
import com.metopsis.server.api.view.JobView;
import com.metopsis.server.api.view.PlaybackCheckView;
import com.metopsis.server.api.view.PlaybackLinkView;
import com.metopsis.server.api.view.PlaybackPackageView;
import com.metopsis.server.api.view.PlaybackView;
import com.metopsis.server.api.view.SubmissionView;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole delivery path: the server packages an encrypted clip into the media root, the nginx of
 * {@code deploy/hls-nginx} (its own compose project and port, so a running one is left alone)
 * serves it, the server's self-check passes every row, and FFmpeg plays a link the server made,
 * decrypting over HTTP. Skips itself without FFmpeg or Docker.
 */
class NginxPlaybackIT {

  private static final String PROJECT = "metopsis-hls-it";
  private static final Path COMPOSE = Path.of("..", "deploy", "hls-nginx", "compose.yaml").toAbsolutePath().normalize();
  private static final String PACKAGE = "movies/Clip (2024)/hls/master.m3u8";
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static Map<String, String> composeEnv;
  private static boolean composeUp;
  private static ConfigurableApplicationContext server;
  private static URI base;
  private static String nginx;

  @BeforeAll
  static void start() throws Exception {
    TestMedia.binary(); // skips the class without FFmpeg
    assumeTrue(run(List.of("docker", "version", "--format", "{{.Server.Version}}"), Map.of(), Duration.ofSeconds(20)) == 0, "Docker is not available");

    Path dir = TestMedia.workDir().resolve("playback");
    deleteTree(dir);
    Path media = Files.createDirectories(dir.resolve("media"));
    Path keys = Files.createDirectories(dir.resolve("keys"));
    byte[] tokenKey = new byte[32];
    new SecureRandom().nextBytes(tokenKey);
    String key = Base64.getEncoder().encodeToString(tokenKey);
    int port = freePort();
    nginx = "http://localhost:" + port;

    composeEnv = Map.of("HLS_PORT", Integer.toString(port), "HLS_TOKEN_KEY", key, "METOPSIS_MEDIA_ROOT", media.toString(), "METOPSIS_KEY_STORE", keys.toString());
    composeUp = true;
    int up = run(List.of("docker", "compose", "-p", PROJECT, "-f", COMPOSE.toString(), "up", "-d", "--wait"), composeEnv, Duration.ofMinutes(3));
    assertEquals(0, up, "docker compose up");

    Files.copy(TestMedia.sample(), dir.resolve("movie.mp4"));
    server =
        new SpringApplication(MetopsisServerApplication.class)
            .run(
                "--server.port=0",
                "--metopsis.server.jobs-directory=" + dir,
                "--metopsis.engine.shutdown-grace=1s",
                "--METOPSIS_PLAYBACK_TOKEN_KEY=" + key,
                "--metopsis.server.playback.base-url=" + nginx,
                "--metopsis.server.playback.media-root=" + media,
                "--metopsis.server.playback.key-store=" + keys);
    base = URI.create("http://localhost:" + server.getEnvironment().getProperty("local.server.port"));
  }

  @AfterAll
  static void stop() throws Exception {
    if (server != null) {
      server.close();
    }
    if (composeUp) {
      run(List.of("docker", "compose", "-p", PROJECT, "-f", COMPOSE.toString(), "down"), composeEnv, Duration.ofMinutes(1));
    }
  }

  @Test
  void anEncryptedPackagePlaysThroughNginxAndNothingElseIsServed() throws Exception {
    HttpResponse<String> created = post("/api/jobs", "application/yaml", """
        apiVersion: metopsis/v1
        kind: JobBatch
        jobs:
          - id: clip
            task: { type: hls, input: movie.mp4, output: "media/movies/Clip (2024)/hls", ladder: [360p], hardware: { type: cpu, speed: fast }, segmentDuration: 2s, encryption: aes-128 }
        """);
    assertEquals(201, created.statusCode(), created.body());
    List<String> ids = JSON.readValue(created.body(), SubmissionView.class).jobs().stream().map(JobView::id).toList();
    for (String id : ids) {
      JobView job = awaitTerminal(id);
      assertEquals(JobState.SUCCEEDED, job.status(), job.name() + ": " + job.error());
    }

    PlaybackView playback = JSON.readValue(get("/api/playback").body(), PlaybackView.class);
    assertTrue(playback.configured(), playback.problem());
    PlaybackPackageView pkg = playback.packages().stream().filter(p -> p.path().equals(PACKAGE)).findFirst().orElseThrow(() -> new AssertionError(playback.packages().toString()));
    assertEquals("movie", pkg.prefix());
    assertEquals("Clip (2024)", pkg.title());
    assertTrue(pkg.encrypted());

    HttpResponse<String> checked = post("/api/playback/checks", "application/json", JSON.writeValueAsString(Map.of("path", PACKAGE)));
    assertEquals(200, checked.statusCode(), checked.body());
    List<PlaybackCheckView> rows = JSON.readValue(checked.body(), new TypeReference<List<PlaybackCheckView>>() {});
    assertTrue(rows.size() >= 12, rows.toString());
    List<PlaybackCheckView> failed = rows.stream().filter(r -> !r.passed()).toList();
    assertTrue(failed.isEmpty(), failed.toString());
    assertTrue(rows.stream().anyMatch(r -> r.name().equals("Content key")), rows.toString());
    assertTrue(rows.stream().anyMatch(r -> r.name().equals("Segment is encrypted")), rows.toString());

    HttpResponse<String> linked = post("/api/playback/links", "application/json", JSON.writeValueAsString(Map.of("path", PACKAGE, "contentId", "3234", "ttlSeconds", 300)));
    assertEquals(200, linked.statusCode(), linked.body());
    PlaybackLinkView link = JSON.readValue(linked.body(), PlaybackLinkView.class);
    assertTrue(link.url().startsWith(nginx + "/movie/3234/master/"), link.url());
    assertFalse(link.url().contains("Clip") || link.url().contains("m3u8"), link.url());
    assertTrue(link.expiresAt().isAfter(Instant.now()));

    // FFmpeg's HLS demuxer refuses extensionless segment URLs unless told otherwise
    TestMedia.ffmpeg()
        .run(
            FFmpegCommand.create()
                .global(g -> g.withOverwrite(true))
                .input(Input.of(link.url()).option("-extension_picky", "0"))
                .output(Output.discard().map(StreamSpecifier.video(0).fromInput(0)).map(StreamSpecifier.audio(0).fromInput(0))))
        .orThrow();
  }

  private static JobView awaitTerminal(String id) throws Exception {
    Instant deadline = Instant.now().plus(Duration.ofMinutes(3));
    while (true) {
      JobView job = JSON.readValue(get("/api/jobs/" + id).body(), JobView.class);
      if (job.status().isTerminal()) {
        return job;
      }
      assertTrue(Instant.now().isBefore(deadline), "job " + id + " still " + job.status());
      Thread.onSpinWait();
      TimeUnit.MILLISECONDS.sleep(200);
    }
  }

  private static HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return HTTP.send(HttpRequest.newBuilder(base.resolve(path)).build(), HttpResponse.BodyHandlers.ofString());
  }

  private static HttpResponse<String> post(String path, String type, String body) throws IOException, InterruptedException {
    return HTTP.send(
        HttpRequest.newBuilder(base.resolve(path)).header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
        HttpResponse.BodyHandlers.ofString());
  }

  /** Runs a command with its output inherited; the exit code, or -1 when it could not start. */
  private static int run(List<String> command, Map<String, String> env, Duration timeout) throws InterruptedException {
    ProcessBuilder builder = new ProcessBuilder(new ArrayList<>(command)).inheritIO();
    builder.environment().putAll(env);
    Process process;
    try {
      process = builder.start();
    } catch (IOException e) {
      return -1;
    }
    try {
      if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        return -1;
      }
      return process.exitValue();
    } finally {
      if (process.isAlive()) {
        process.destroyForcibly();
      }
    }
  }

  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  private static void deleteTree(Path dir) throws IOException {
    if (!Files.exists(dir)) {
      return;
    }
    try (Stream<Path> paths = Files.walk(dir)) {
      for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(p);
      }
    }
  }
}
