package com.metopsis.server.it;

import com.metopsis.core.testing.TestMedia;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.server.api.view.JobEventView;
import com.metopsis.server.api.view.LogLineView;
import com.metopsis.server.api.view.SubmissionView;
import com.metopsis.server.MetopsisServerApplication;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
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
 * The real server on a random port, driven over HTTP like a client would: submit a job file,
 * follow it on the event stream, resume with {@code Last-Event-ID}, and shut down with streams
 * open (they must end, not hold the shutdown).
 */
class ServerIT {

  private static ConfigurableApplicationContext server;
  private static URI base;
  private static Path dir;
  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration WAIT = Duration.ofSeconds(30);

  /** One server-sent event; {@code name} is "message" when the stream set none. */
  record Sse(String id, String name, String data) {}

  @BeforeAll
  static void start() throws IOException {
    TestMedia.binary(); // skips the class without FFmpeg
    dir = Files.createDirectories(TestMedia.workDir().resolve("server"));
    server =
        new SpringApplication(MetopsisServerApplication.class)
            .run("--server.port=0", "--metopsis.server.jobs-directory=" + dir, "--metopsis.engine.shutdown-grace=1s",
                "--metopsis.server.events.heartbeat=1s");
    base = URI.create("http://localhost:" + server.getEnvironment().getProperty("local.server.port"));
  }

  @AfterAll
  static void stop() {
    if (server != null) {
      server.close();
    }
  }

  /** Reads the stream on a virtual thread into a queue; the queue gets {@code END} when it closes. */
  static final class EventStream {
    static final Sse END = new Sse("", "<end>", "");
    final BlockingQueue<Sse> events = new LinkedBlockingQueue<>();
    final Thread reader;

    EventStream(String lastEventId) throws Exception {
      HttpRequest.Builder request = HttpRequest.newBuilder(base.resolve("/api/events")).header("Accept", "text/event-stream");
      if (lastEventId != null) {
        request.header("Last-Event-ID", lastEventId);
      }
      HttpResponse<Stream<String>> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofLines());
      assertEquals(200, response.statusCode());
      reader = Thread.ofVirtual().start(() -> {
        try (Stream<String> lines = response.body()) {
          String id = null;
          String name = "message";
          StringBuilder data = new StringBuilder();
          for (String line : (Iterable<String>) lines::iterator) {
            if (line.isEmpty()) {
              if (!data.isEmpty()) {
                events.add(new Sse(id, name, data.toString()));
              }
              id = null;
              name = "message";
              data.setLength(0);
            } else if (line.startsWith("id:")) {
              id = line.substring(3).strip();
            } else if (line.startsWith("event:")) {
              name = line.substring(6).strip();
            } else if (line.startsWith("data:")) {
              data.append(line.substring(5).strip());
            } // ":" comments are heartbeats
          }
        } catch (RuntimeException e) {
          // connection closed by the server
        } finally {
          events.add(END);
        }
      });
    }

    Sse next() throws InterruptedException {
      Sse e = events.poll(WAIT.toSeconds(), TimeUnit.SECONDS);
      assertTrue(e != null, "no event within " + WAIT);
      return e;
    }

    /** Job events up to and including the first {@code until} event of {@code jobId}. */
    List<Sse> until(String jobId, String until) throws InterruptedException {
      List<Sse> seen = new ArrayList<>();
      while (true) {
        Sse e = next();
        assertFalse(e == END, "stream ended early after " + seen);
        if (e.name().startsWith("job-") && view(e).job().id().equals(jobId)) {
          seen.add(e);
          if (e.name().equals(until)) {
            return seen;
          }
        }
      }
    }
  }

  static JobEventView view(Sse e) {
    return JSON.readValue(e.data(), JobEventView.class);
  }

  static HttpResponse<String> post(String path, String yaml) throws Exception {
    return HTTP.send(
        HttpRequest.newBuilder(base.resolve(path)).header("Content-Type", "application/yaml").POST(HttpRequest.BodyPublishers.ofString(yaml)).build(),
        HttpResponse.BodyHandlers.ofString());
  }

  static HttpResponse<String> get(String path) throws Exception {
    return HTTP.send(HttpRequest.newBuilder(base.resolve(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
  }

  @Test
  void followsAJobOverServerSentEventsAndResumes() throws Exception {
    EventStream live = new EventStream(null);
    Sse connected = live.next();
    assertEquals("connected", connected.name()); // subscribed: nothing submitted from now on is missed

    HttpResponse<String> created = post("/api/jobs", """
        apiVersion: metopsis/v1
        kind: JobBatch
        group: it-sse
        jobs:
          - id: clip
            task:
              type: ffmpeg
              args: [-f, lavfi, -i, "testsrc2=size=320x240:rate=25:duration=2", -c:v, libx264, -preset, ultrafast, -y, out/clip.mp4]
              createDirectories: [out]
              mediaDuration: 2s
        """);
    assertEquals(201, created.statusCode(), created.body());
    String jobId = JSON.readValue(created.body(), SubmissionView.class).jobs().getFirst().id();

    List<Sse> events = live.until(jobId, "job-succeeded");
    List<String> types = events.stream().map(Sse::name).toList();
    // no "job-queued": a job without dependencies is runnable on submission
    assertTrue(types.containsAll(List.of("job-submitted", "job-started", "job-succeeded")), types.toString());
    assertTrue(Files.size(dir.resolve("out/clip.mp4")) > 0, "relative output written in the jobs directory");
    for (int i = 1; i < events.size(); i++) {
      assertTrue(view(events.get(i)).sequence() > view(events.get(i - 1)).sequence(), "sequences increase");
      assertTrue(view(events.get(i)).job().version() >= view(events.get(i - 1)).job().version(), "versions never go back");
    }

    // a client that lost the connection after "job-started" gets exactly what followed
    Sse started = events.stream().filter(e -> e.name().equals("job-started")).findFirst().orElseThrow();
    EventStream resumed = new EventStream(started.id());
    assertEquals(started.id(), resumed.next().id(), "connected carries the resume position");
    List<Sse> replayed = resumed.until(jobId, "job-succeeded");
    assertEquals(events.subList(events.indexOf(started) + 1, events.size()).stream().map(Sse::id).toList(),
        replayed.stream().map(Sse::id).toList());

    // an id from another server instance cannot be resumed
    EventStream foreign = new EventStream("another-instance-3");
    assertEquals("connected", foreign.next().name());
    assertEquals("reset", foreign.next().name());

    List<LogLineView> log = JSON.readValue(get("/api/jobs/" + jobId + "/log").body(), new TypeReference<>() {});
    assertEquals("com.metopsis.engine", log.getFirst().logger(), log.getFirst().message());
    assertTrue(log.stream().anyMatch(l -> l.logger().equals("com.metopsis.engine.task.ffmpeg") && l.message().startsWith("ffmpeg -f lavfi")),
        log::toString);
  }

  @Test
  void shutdownEndsOpenStreams() throws Exception {
    // its own server, so closing it does not affect the other test
    ConfigurableApplicationContext own =
        new SpringApplication(MetopsisServerApplication.class)
            .run("--server.port=0", "--metopsis.server.jobs-directory=" + dir, "--metopsis.engine.shutdown-grace=1s");
    URI saved = base;
    try {
      base = URI.create("http://localhost:" + own.getEnvironment().getProperty("local.server.port"));
      EventStream stream = new EventStream(null);
      assertEquals("connected", stream.next().name());
      long start = System.nanoTime();
      own.close();
      Sse last;
      do {
        last = stream.next();
      } while (last != EventStream.END);
      assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(10)) < 0, "shutdown was held by the stream");
    } finally {
      base = saved;
      own.close();
    }
  }

  /** The bundled UI: page, hashed assets with long caching, SPA fallback. */
  @Test
  void servesTheUi() throws Exception {
    HttpResponse<String> page = HTTP.send(HttpRequest.newBuilder(base.resolve("/")).build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(200, page.statusCode());
    assertTrue(page.body().contains("<div id=\"root\">"), page.body());
    HttpResponse<String> deepLink =
        HTTP.send(HttpRequest.newBuilder(base.resolve("/jobs/0b7e6c0e-6d8a-4c1e-9a31-2f5d0c1e9b11")).build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(200, deepLink.statusCode());
    assertEquals(page.body(), deepLink.body(), "a reload on a client route gets the page");
    assertEquals("no-cache", deepLink.headers().firstValue("Cache-Control").orElse(""), "the URLs users load, not only /index.html");
    assertEquals("no-cache", page.headers().firstValue("Cache-Control").orElse(""));
    HttpResponse<String> index = HTTP.send(HttpRequest.newBuilder(base.resolve("/index.html")).build(), HttpResponse.BodyHandlers.ofString());
    assertEquals("no-cache", index.headers().firstValue("Cache-Control").orElse(""), "a deploy is picked up at once");

    java.util.regex.Matcher script = java.util.regex.Pattern.compile("src=\"(/assets/[^\"]+\\.js)\"").matcher(page.body());
    assertTrue(script.find(), page.body());
    HttpResponse<String> asset = HTTP.send(HttpRequest.newBuilder(base.resolve(script.group(1))).build(), HttpResponse.BodyHandlers.ofString());
    assertEquals(200, asset.statusCode());
    assertTrue(asset.headers().firstValue("Cache-Control").orElse("").contains("immutable"), asset.headers().toString());
    assertTrue(asset.headers().firstValue("Content-Type").orElse("").contains("javascript"), asset.headers().toString());

    HttpResponse<String> config = HTTP.send(HttpRequest.newBuilder(base.resolve("/api/ui-config")).build(), HttpResponse.BodyHandlers.ofString());
    assertEquals("{\"oidc\":null}", config.body());
  }
}
