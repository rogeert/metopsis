package com.metopsis.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.metopsis.api.JobEventView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.TaskView;
import com.metopsis.client.ApiJson;
import com.metopsis.client.EventStream;
import com.metopsis.client.MetopsisClient;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@code --wait} against a stub server: which events count, and when it refetches. */
class JobWaiterTest {

  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");

  private HttpServer server;
  private MetopsisClient client;
  private final CountDownLatch release = new CountDownLatch(1);
  private final Map<String, Queue<JobView>> snapshots = new ConcurrentHashMap<>();
  private final AtomicInteger gets = new AtomicInteger();
  private volatile String stream = "";
  private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
  private final PrintStream log = new PrintStream(bytes, true, StandardCharsets.UTF_8);

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/api/events", this::events);
    server.createContext("/api/jobs/", this::job);
    server.start();
    client = MetopsisClient.builder(URI.create("http://127.0.0.1:" + server.getAddress().getPort())).build();
  }

  @AfterEach
  void stop() {
    release.countDown();
    client.close();
    server.stop(0);
  }

  private void events(HttpExchange exchange) throws IOException {
    exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
    exchange.sendResponseHeaders(200, 0);
    OutputStream out = exchange.getResponseBody();
    out.write(stream.getBytes(StandardCharsets.UTF_8));
    out.flush();
    try {
      release.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    out.close();
  }

  private void job(HttpExchange exchange) throws IOException {
    try (exchange) {
      gets.incrementAndGet();
      String id = exchange.getRequestURI().getPath().substring("/api/jobs/".length());
      Queue<JobView> answers = snapshots.getOrDefault(id, new ArrayDeque<>());
      JobView next = answers.size() > 1 ? answers.poll() : answers.peek(); // the last one repeats
      byte[] body = ApiJson.mapper().writeValueAsBytes(next);
      exchange.getResponseHeaders().add("Content-Type", "application/json");
      exchange.sendResponseHeaders(200, body.length);
      exchange.getResponseBody().write(body);
    }
  }

  static JobView job(String id, JobState state, long version, String error) {
    Instant finished = state.isTerminal() ? T.plusSeconds(5) : null;
    return new JobView(id, null, "clip-" + id, state, 0, "default", Map.of(), 1, 2, List.of(), false, T, T, T, state == JobState.QUEUED ? null : T,
        finished, null, null, null, error, null, new TaskView("ffmpeg", Map.of()), version);
  }

  private static String event(String sseId, String type, JobView job) {
    return "id:" + sseId + "\nevent:" + type + "\ndata:" + ApiJson.mapper().writeValueAsString(new JobEventView(1, type, T, job)) + "\n\n";
  }

  private void serve(String id, JobView... answers) {
    snapshots.put(id, new ArrayDeque<>(List.of(answers)));
  }

  private String log() {
    return bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n");
  }

  @Test
  void followsEventsIgnoresStaleAndForeignOnesAndRefetchesOnReset() throws Exception {
    JobView submitted = job("1", JobState.QUEUED, 1, null);
    serve("1", submitted, job("1", JobState.SUCCEEDED, 5, null)); // before the events, after the reset
    stream = "id:i-0\nevent:connected\ndata:{}\n\n"
        + event("i-1", "job-submitted", submitted) // not newer than the snapshot: no line
        + event("i-2", "job-started", job("2", JobState.RUNNING, 2, null)) // another job
        + event("i-3", "job-started", job("1", JobState.RUNNING, 2, null))
        + "id:i-9\nevent:reset\ndata:{}\n\n";
    try (EventStream events = client.events(Optional.empty())) {
      JobWaiter.awaitConnected(events);
      List<JobView> done = new JobWaiter(client, log).await(events, List.of(submitted));
      assertEquals(JobState.SUCCEEDED, done.getFirst().status());
    }
    assertEquals("▶ clip-1\n✓ clip-1  0:05\n", log());
    assertEquals(2, gets.get(), "one refresh at the start, one after the reset");
  }

  @Test
  void quietStreamsAreBackedByRefetching() throws Exception {
    JobView submitted = job("1", JobState.QUEUED, 1, null);
    serve("1", submitted, job("1", JobState.RUNNING, 2, null), job("1", JobState.FAILED, 3, "boom"));
    stream = "id:i-0\nevent:connected\ndata:{}\n\n";
    try (EventStream events = client.events(Optional.empty())) {
      JobWaiter.awaitConnected(events);
      JobWaiter waiter = new JobWaiter(client, log);
      waiter.quiet = Duration.ofMillis(100);
      List<JobView> done = waiter.await(events, List.of(submitted));
      assertEquals(false, JobWaiter.allSucceeded(done));
      assertEquals("1 failed", JobWaiter.summary(done));
    }
    assertEquals("▶ clip-1\n✗ clip-1  boom\n", log());
  }

  @Test
  void jobsAlreadyFinishedReturnAtOnce() throws Exception {
    stream = "id:i-0\nevent:connected\ndata:{}\n\n";
    try (EventStream events = client.events(Optional.empty())) {
      JobWaiter.awaitConnected(events);
      List<JobView> done = new JobWaiter(client, log).await(events, List.of(job("1", JobState.SUCCEEDED, 4, null), job("2", JobState.SKIPPED, 2, "a failed")));
      assertEquals("1 succeeded, 1 skipped", JobWaiter.summary(done));
    }
    assertEquals(0, gets.get(), "finished jobs are not refetched");
    assertEquals("", log());
  }
}
