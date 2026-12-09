package com.metopsis.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.api.JobEventView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.LogLineView;
import com.metopsis.api.SubmissionView;
import com.metopsis.server.MetopsisServerApplication;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two real servers (the "postgres" profile, real FFmpeg on lavfi media) sharing one PostgreSQL: a
 * batch submitted to one runs exactly once across both, the other sees it live over SSE, and a third
 * server started after the first stopped still lists the jobs and serves the persisted, filtered log.
 * Ports are random; 8080 is never used.
 */
@Testcontainers(disabledWithoutDocker = true)
class PostgresServerIT {

  private static final HttpClient HTTP = HttpClient.newHttpClient();
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration WAIT = Duration.ofSeconds(60);
  private static final int JOBS = 8;

  private static PostgreSQLContainer postgres;
  private static Path dir;
  private static ConfigurableApplicationContext serverA;
  private static ConfigurableApplicationContext serverB;
  private static ConfigurableApplicationContext serverC;

  @BeforeAll
  static void start() throws Exception {
    TestMedia.binary(); // skips the class without FFmpeg
    dir = Files.createDirectories(TestMedia.workDir().resolve("postgres-server"));
    postgres = new PostgreSQLContainer("postgres:18-alpine");
    postgres.start();
    serverA = server("a");
    serverB = server("b");
  }

  @AfterAll
  static void stop() {
    for (ConfigurableApplicationContext server : new ConfigurableApplicationContext[] {serverC, serverB, serverA}) {
      if (server != null) {
        server.close();
      }
    }
    if (postgres != null) {
      postgres.stop();
    }
  }

  private static ConfigurableApplicationContext server(String workerId) {
    return new SpringApplication(MetopsisServerApplication.class)
        .run(
            "--spring.profiles.active=postgres",
            "--METOPSIS_DB_URL=" + postgres.getJdbcUrl(),
            "--METOPSIS_DB_USER=" + postgres.getUsername(),
            "--METOPSIS_DB_PASSWORD=" + postgres.getPassword(),
            "--server.port=0",
            "--metopsis.server.jobs-directory=" + dir,
            "--metopsis.engine.worker-id=" + workerId,
            "--metopsis.engine.pools.default=1", // one at a time per server: the batch must spread
            "--metopsis.engine.poll-interval=200ms",
            "--metopsis.engine.shutdown-grace=1s",
            "--metopsis.server.events.heartbeat=1s",
            "--metopsis.logs.persist=true",
            "--metopsis.logs.levels.root=info",
            "--metopsis.logs.levels.com.metopsis.ffmpeg=warn");
  }

  private static URI base(ConfigurableApplicationContext server) {
    return URI.create("http://localhost:" + server.getEnvironment().getProperty("local.server.port"));
  }

  private static HttpResponse<String> get(ConfigurableApplicationContext server, String path) throws Exception {
    return HTTP.send(HttpRequest.newBuilder(base(server).resolve(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
  }

  private static List<JobView> jobs(ConfigurableApplicationContext server, String query) throws Exception {
    HttpResponse<String> response = get(server, "/api/jobs" + query);
    assertEquals(200, response.statusCode(), response.body());
    return JSON.readValue(response.body(), new TypeReference<>() {});
  }

  /** The job's log from {@code server}, once the final "succeeded" line has been persisted. */
  private static List<LogLineView> log(ConfigurableApplicationContext server, String jobId) throws Exception {
    List<LogLineView> log = List.of();
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (System.nanoTime() < deadline) {
      HttpResponse<String> response = get(server, "/api/jobs/" + jobId + "/log");
      assertEquals(200, response.statusCode(), response.body());
      log = JSON.readValue(response.body(), new TypeReference<>() {});
      if (log.stream().anyMatch(l -> l.message().equals("succeeded"))) {
        break;
      }
      Thread.sleep(100);
    }
    return log;
  }

  private static String batch() {
    StringBuilder yaml = new StringBuilder("apiVersion: metopsis/v1\nkind: JobBatch\ngroup: it-pg\njobs:\n");
    for (int i = 0; i < JOBS; i++) {
      yaml.append("  - id: clip").append(i).append("\n")
          .append("    retry: { attempts: 1 }\n")
          .append("    task:\n")
          .append("      type: ffmpeg\n")
          .append("      args: [-f, lavfi, -i, \"testsrc2=size=320x240:rate=25:duration=1\", -c:v, libx264, -preset, ultrafast, -y, \"out/pg")
          .append(i).append(".mp4\"]\n")
          .append("      createDirectories: [out]\n")
          .append("      mediaDuration: 1s\n");
    }
    return yaml.toString();
  }

  /** A minimal reader of {@code /api/events}: job events into a queue. */
  private static final class Events implements AutoCloseable {
    final BlockingQueue<JobEventView> events = new LinkedBlockingQueue<>();
    final BlockingQueue<String> names = new LinkedBlockingQueue<>();
    private final Thread reader;

    Events(ConfigurableApplicationContext server) throws Exception {
      HttpResponse<Stream<String>> response =
          HTTP.send(
              HttpRequest.newBuilder(base(server).resolve("/api/events")).header("Accept", "text/event-stream").build(),
              HttpResponse.BodyHandlers.ofLines());
      assertEquals(200, response.statusCode());
      reader =
          Thread.ofVirtual()
              .start(
                  () -> {
                    try (Stream<String> lines = response.body()) {
                      String name = "message";
                      StringBuilder data = new StringBuilder();
                      for (String line : (Iterable<String>) lines::iterator) {
                        if (line.isEmpty()) {
                          if (!data.isEmpty()) {
                            names.add(name);
                            if (name.startsWith("job-")) {
                              events.add(JSON.readValue(data.toString(), JobEventView.class));
                            }
                          }
                          name = "message";
                          data.setLength(0);
                        } else if (line.startsWith("event:")) {
                          name = line.substring(6).strip();
                        } else if (line.startsWith("data:")) {
                          data.append(line.substring(5).strip());
                        }
                      }
                    } catch (RuntimeException e) {
                      // closed
                    }
                  });
    }

    /** Waits for the "connected" event: from then on nothing submitted is missed. */
    void awaitConnected() throws InterruptedException {
      while (true) {
        String name = names.poll(WAIT.toSeconds(), TimeUnit.SECONDS);
        assertTrue(name != null, "no connected event");
        if (name.equals("connected")) {
          return;
        }
      }
    }

    @Override
    public void close() {
      reader.interrupt();
    }
  }

  @Test
  void aBatchRunsOnceAcrossTwoServersAndTheHistorySurvivesAThird() throws Exception {
    List<String> ids;
    Set<String> seenByB = new java.util.HashSet<>();
    try (Events onB = new Events(serverB)) {
      onB.awaitConnected();
      HttpResponse<String> created =
          HTTP.send(
              HttpRequest.newBuilder(base(serverA).resolve("/api/jobs"))
                  .header("Content-Type", "application/yaml")
                  .POST(HttpRequest.BodyPublishers.ofString(batch()))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertEquals(201, created.statusCode(), created.body());
      ids = JSON.readValue(created.body(), SubmissionView.class).jobs().stream().map(j -> j.id()).toList();
      assertEquals(JOBS, ids.size());

      // B's event stream shows A's jobs: every id is submitted and succeeds, seen from B
      Set<String> submitted = new java.util.HashSet<>();
      Set<String> succeeded = new java.util.HashSet<>();
      long deadline = System.nanoTime() + Duration.ofSeconds(120).toNanos();
      while ((submitted.size() < JOBS || succeeded.size() < JOBS) && System.nanoTime() < deadline) {
        JobEventView event = onB.events.poll(5, TimeUnit.SECONDS);
        if (event == null || !ids.contains(event.job().id())) {
          continue;
        }
        seenByB.add(event.job().id());
        if (event.type().equals("job-submitted")) {
          submitted.add(event.job().id());
        }
        if (event.type().equals("job-succeeded")) {
          succeeded.add(event.job().id());
        }
      }
      assertEquals(Set.copyOf(ids), succeeded, "B did not see every job succeed; submitted " + submitted);
    }
    assertEquals(Set.copyOf(ids), seenByB);

    // exactly once: one attempt each, and both servers did work
    List<JobView> finished = jobs(serverB, "?group=it-pg&limit=100");
    assertEquals(JOBS, finished.size());
    for (JobView job : finished) {
      assertEquals(JobState.SUCCEEDED, job.status(), job.toString());
      assertEquals(1, job.attempt(), "ran more than once: " + job);
    }
    // a finished job no longer names its worker: the engine's own log line does
    Set<String> workers = new java.util.HashSet<>();
    for (String id : ids) {
      List<String> started = log(serverB, id).stream().map(LogLineView::message).filter(m -> m.contains(" started on ")).toList();
      assertEquals(1, started.size(), "exactly one start per job: " + started);
      workers.add(started.getFirst().substring(started.getFirst().lastIndexOf(' ') + 1));
    }
    assertEquals(Set.of("a", "b"), workers, "the batch should have spread over both servers");
    for (int i = 0; i < JOBS; i++) {
      assertTrue(Files.size(dir.resolve("out/pg" + i + ".mp4")) > 0);
    }

    // stop A; a new server on the same database still has everything
    serverA.close();
    serverA = null;
    serverC = server("c");
    List<JobView> listed = jobs(serverC, "?group=it-pg&limit=100");
    assertEquals(Set.copyOf(ids), Set.copyOf(listed.stream().map(JobView::id).toList()));

    // the log of a finished job, served by a server that never ran it: persisted lines only,
    // filtered (FFmpeg's own info output dropped; engine and task lines kept)
    String jobId = ids.getFirst();
    List<LogLineView> log = log(serverC, jobId);
    List<String> loggers = log.stream().map(LogLineView::logger).distinct().toList();
    assertTrue(loggers.contains("com.metopsis.jobs.engine"), loggers.toString());
    assertTrue(loggers.contains("com.metopsis.jobs.task.ffmpeg"), loggers.toString());
    assertTrue(log.stream().anyMatch(l -> l.message().startsWith("ffmpeg -f lavfi")), log.toString());
    for (LogLineView line : log) {
      if (line.logger().equals("com.metopsis.ffmpeg")) {
        assertTrue(line.level().equals("warning") || line.level().equals("error") || line.level().equals("fatal"),
            "FFmpeg output below warning must not be persisted: " + line);
      }
    }
    assertFalse(log.isEmpty());

    // ?before= pages through the history without repeats
    List<String> everything = jobs(serverC, "?limit=1000").stream().map(JobView::id).toList();
    assertTrue(everything.containsAll(ids));
    List<String> paged = new ArrayList<>();
    List<JobView> page = jobs(serverC, "?limit=3");
    while (!page.isEmpty()) {
      page.forEach(j -> paged.add(j.id()));
      page = jobs(serverC, "?limit=3&before=" + page.getLast().id());
    }
    assertEquals(everything, paged);
  }
}
