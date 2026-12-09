package com.metopsis.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.api.JobEventView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.ProblemView;
import com.metopsis.api.SubmissionView;
import com.metopsis.api.TaskView;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Against a stub server: the exact requests the client sends and how it reads the answers. */
class MetopsisClientTest {

  private static final Instant T = Instant.parse("2026-12-06T10:00:00Z");
  private static final Duration WAIT = Duration.ofSeconds(10);

  /** A request as the stub saw it. */
  record Seen(String method, String uri, Map<String, List<String>> headers, String body) {
    String header(String name) {
      return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name)).map(e -> e.getValue().getFirst()).findFirst().orElse(null);
    }
  }

  /**
   * What the stub answers, one per request in order.
   *
   * @param holdOpen null to end the response after the body; otherwise the body is streamed and
   *     the response stays open until the latch is released (a live event stream)
   */
  record Answer(int status, String type, String body, CountDownLatch holdOpen) {}

  private HttpServer server;
  private final BlockingQueue<Seen> seen = new LinkedBlockingQueue<>();
  private final BlockingQueue<Answer> answers = new LinkedBlockingQueue<>();
  private MetopsisClient client;

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", this::handle);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor()); // held-open streams must not block other requests
    server.start();
    client = MetopsisClient.builder(base()).bearerToken("t0k3n").reconnectFor(Duration.ofMillis(500)).build();
  }

  @AfterEach
  void stop() {
    held.forEach(CountDownLatch::countDown);
    client.close();
    server.stop(0);
  }

  private final List<CountDownLatch> held = new java.util.concurrent.CopyOnWriteArrayList<>();

  private URI base() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/metopsis");
  }

  private void handle(HttpExchange exchange) throws IOException {
    try (exchange) {
      String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      seen.add(new Seen(exchange.getRequestMethod(), exchange.getRequestURI().toString(), Map.copyOf(exchange.getRequestHeaders()), body));
      Answer answer = answers.poll();
      if (answer == null) {
        answer = new Answer(500, "text/plain", "no answer scripted", null);
      }
      byte[] bytes = answer.body().getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add("Content-Type", answer.type());
      if (answer.holdOpen() != null) {
        exchange.sendResponseHeaders(answer.status(), 0); // chunked
        OutputStream out = exchange.getResponseBody();
        out.write(bytes);
        out.flush();
        try {
          answer.holdOpen().await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        out.close();
        return;
      }
      exchange.sendResponseHeaders(answer.status(), bytes.length == 0 ? -1 : bytes.length);
      if (bytes.length > 0) {
        try (OutputStream out = exchange.getResponseBody()) {
          out.write(bytes);
        }
      }
    }
  }

  private void answer(int status, String type, String body) {
    answers.add(new Answer(status, type, body, null));
  }

  /** An event stream that stays open until the returned latch is released. */
  private CountDownLatch openStream(String body) {
    CountDownLatch latch = new CountDownLatch(1);
    held.add(latch);
    answers.add(new Answer(200, "text/event-stream", body, latch));
    return latch;
  }

  private static void awaitEnd(Thread thread) throws InterruptedException {
    assertTrue(thread.join(Duration.ofSeconds(5)), "reader thread still running: " + thread.getState());
  }

  private Seen request() throws InterruptedException {
    Seen s = seen.poll(WAIT.toSeconds(), TimeUnit.SECONDS);
    assertTrue(s != null, "no request");
    return s;
  }

  static JobView job(String id, JobState state, long version) {
    return new JobView(id, "g", "clip", state, 0, "default", Map.of("job", "clip"), 1, 3, List.of(), false, T, T, T, T, null, null, null,
        "w1", null, null, new TaskView("ffmpeg", Map.of("arguments", List.of("-i", "a.mp4"))), version);
  }

  private static String json(Object value) {
    return ApiJson.mapper().writeValueAsString(value);
  }

  @Test
  void listingSendsTheFilterAndTheToken() throws Exception {
    answer(200, "application/json", json(List.of(job("1", JobState.RUNNING, 4))));
    JobFilter filter = JobFilter.all().withStatuses(Set.of(JobState.RUNNING, JobState.FAILED)).withGroup("my movies").withLabel("job", "a=b").withLimit(5);

    List<JobView> jobs = client.jobs(filter);

    assertEquals(List.of(job("1", JobState.RUNNING, 4)), jobs);
    Seen s = request();
    assertEquals("GET", s.method());
    assertEquals("/metopsis/api/jobs?status=RUNNING&status=FAILED&group=my+movies&label=job%3Da%3Db&limit=5", s.uri());
    assertEquals("Bearer t0k3n", s.header("Authorization"));
  }

  @Test
  void listingSendsTheCursor() throws Exception {
    answer(200, "application/json", "[]");

    client.jobs(JobFilter.all().withLimit(2).withBefore("j 9"));

    assertEquals("/metopsis/api/jobs?limit=2&before=j+9", request().uri());
  }

  @Test
  void submittingSendsTheFileAsYamlWithVariables() throws Exception {
    answer(201, "application/json", json(new SubmissionView("g", List.of(job("1", JobState.QUEUED, 1)), List.of("w"))));

    SubmissionView submission = client.submit("jobs: []\n", Map.of("name", "a b&c"));

    assertEquals("1", submission.jobs().getFirst().id());
    Seen s = request();
    assertEquals("POST", s.method());
    assertEquals("/metopsis/api/jobs?var=name%3Da+b%26c", s.uri());
    assertEquals("application/yaml", s.header("Content-Type"));
    assertEquals("jobs: []\n", s.body());
  }

  @Test
  void problemsBecomeApiExceptionsWithEveryJobFileProblem() throws Exception {
    answer(400, "application/problem+json", """
        {"type":"about:blank","title":"Invalid job file","status":400,"detail":"2 problems in the job file",
         "problems":[{"path":"apiVersion","message":"must be metopsis/v1"},{"path":"jobs[0].task.args","message":"is required"}]}
        """);
    ApiException e = assertThrows(ApiException.class, () -> client.validate("x", Map.of()));
    assertEquals(400, e.status());
    assertEquals("Invalid job file", e.title());
    assertEquals("2 problems in the job file", e.getMessage());
    assertEquals(List.of(new ProblemView("apiVersion", "must be metopsis/v1"), new ProblemView("jobs[0].task.args", "is required")), e.problems());
    assertEquals("/metopsis/api/jobs:validate", request().uri());
  }

  @Test
  void anUnknownJobIsEmptyAndANonProblemErrorStillReadable() throws Exception {
    answer(404, "application/problem+json", "{\"title\":\"Not Found\",\"status\":404,\"detail\":\"No job x\"}");
    assertEquals(Optional.empty(), client.job("x"));
    answer(502, "text/html", "<html>Bad gateway</html>");
    ApiException e = assertThrows(ApiException.class, () -> client.pools());
    assertEquals(502, e.status());
    assertTrue(e.getMessage().startsWith("HTTP 502 from "), e.getMessage());
  }

  @Test
  void pathSegmentsAreEncoded() throws Exception {
    answer(200, "application/json", "{\"cancelled\":2}");
    assertEquals(2, client.cancelGroup("my movies/2026"));
    assertEquals("/metopsis/api/groups/my%20movies%2F2026/cancel", request().uri());
  }

  @Test
  void aServerThatIsNotThereIsUnreachable() {
    int port = server.getAddress().getPort();
    server.stop(0);
    try (MetopsisClient gone = MetopsisClient.builder(URI.create("http://127.0.0.1:" + port)).connectTimeout(Duration.ofSeconds(2)).build()) {
      ServerUnreachableException e = assertThrows(ServerUnreachableException.class, gone::pools);
      assertTrue(e.getMessage().startsWith("Cannot reach the Metopsis server at http://127.0.0.1:" + port), e.getMessage());
    }
  }

  @Test
  void eventStreamParsesEventsAndResumesWithLastEventId() throws Exception {
    JobEventView started = new JobEventView(7, "job-started", T, job("1", JobState.RUNNING, 3));
    // first connection: connected, a heartbeat comment, a multi-field event; then the server closes
    answer(200, "text/event-stream", """
        id:i-6
        event:connected
        data:{"id":"i-6"}

        :keep-alive

        id: i-7
        event: job-started
        data: %s

        """.formatted(json(started)));
    // the reconnect: the server cannot replay any more
    answer(200, "text/event-stream", """
        id:i-9
        event:connected
        data:{"id":"i-7"}

        id:i-9
        event:reset
        data:{"id":"i-9"}

        """);
    try (EventStream events = client.events(Optional.empty())) {
      assertEquals(new ServerEvent.Connected("i-6"), events.next(WAIT));
      assertEquals(new ServerEvent.Job("i-7", started), events.next(WAIT));
      assertEquals(new ServerEvent.Connected("i-9"), events.next(WAIT));
      assertEquals(new ServerEvent.Reset("i-9"), events.next(WAIT));
      assertEquals(Optional.of("i-9"), events.lastEventId());
    }
    Seen first = request();
    assertEquals("/metopsis/api/events", first.uri());
    assertEquals("text/event-stream", first.header("Accept"));
    assertEquals(null, first.header("Last-Event-ID"));
    assertEquals("i-7", request().header("Last-Event-ID"), "resumed after the last event read");
  }

  @Test
  void eventStreamFailsOnAuthenticationErrorsWithoutRetrying() throws Exception {
    answer(401, "application/problem+json", "{\"title\":\"Unauthorized\",\"status\":401}");
    try (EventStream events = client.events(Optional.of("i-3"))) {
      ApiException e = assertThrows(ApiException.class, () -> events.next(WAIT));
      assertEquals(401, e.status());
      assertThrows(ApiException.class, () -> events.next(Duration.ZERO), "stays failed");
    }
    assertEquals("i-3", request().header("Last-Event-ID"));
    assertEquals(null, seen.poll(300, TimeUnit.MILLISECONDS), "no retry");
  }

  @Test
  void eventStreamGivesUpAfterReconnectFor() throws Exception {
    int port = server.getAddress().getPort();
    server.stop(0);
    try (MetopsisClient gone = MetopsisClient.builder(URI.create("http://127.0.0.1:" + port)).reconnectFor(Duration.ofMillis(300)).build();
        EventStream events = gone.events(Optional.empty())) {
      ServerUnreachableException e = assertThrows(ServerUnreachableException.class, () -> {
        while (true) {
          events.next(WAIT);
        }
      });
      assertTrue(e.getMessage().contains("event stream lost"), e.getMessage());
    }
  }

  @Test
  void filterLimitsAreChecked() {
    assertThrows(IllegalArgumentException.class, () -> JobFilter.all().withLimit(0));
    assertThrows(IllegalArgumentException.class, () -> JobFilter.all().withLimit(1001));
    assertInstanceOf(JobFilter.class, JobFilter.all().withLimit(1000));
  }

  @Test
  void aLongHealthyStreamStillReconnectsWhenItDrops() throws Exception {
    JobEventView started = new JobEventView(7, "job-started", T, job("1", JobState.RUNNING, 3));
    CountDownLatch first = openStream("id:i-6\nevent:connected\ndata:{}\n\nid:i-7\nevent:job-started\ndata:" + json(started) + "\n\n");
    // the first retry fails (the server is restarting): the old code gave up right there, because
    // it measured the time since the connection was opened, 1.2 s > reconnectFor
    answer(503, "application/problem+json", "{\"title\":\"Service Unavailable\",\"status\":503}");
    openStream("id:i-7\nevent:connected\ndata:{}\n\n");
    try (EventStream events = client.events(Optional.empty())) {
      assertEquals(new ServerEvent.Connected("i-6"), events.next(WAIT));
      assertEquals("i-7", events.next(WAIT).id());
      // the connection outlives reconnectFor (500 ms)...
      assertEquals(null, events.next(Duration.ofMillis(1200)));
      first.countDown(); // ...then drops
      assertEquals(new ServerEvent.Connected("i-7"), events.next(WAIT), "reconnected instead of giving up");
    }
    request();
    assertEquals("i-7", request().header("Last-Event-ID"), "the failed retry");
    assertEquals("i-7", request().header("Last-Event-ID"), "the successful one");
  }

  @Test
  void aServerThatOnlySaysConnectedAndHangsUpIsGivenUpOn() throws Exception {
    for (int i = 0; i < 100; i++) {
      answer(200, "text/event-stream", "id:i-1\nevent:connected\ndata:{}\n\n");
    }
    try (EventStream events = client.events(Optional.empty())) {
      ServerUnreachableException e = assertThrows(ServerUnreachableException.class, () -> {
        while (true) {
          events.next(WAIT);
        }
      });
      assertTrue(e.getMessage().contains("event stream lost: connection closed by the server"), e.getMessage());
    }
    assertTrue(seen.size() < 10, "backed off instead of reconnecting in a tight loop: " + seen.size() + " connections");
  }

  @Test
  void closeEndsAReaderWaitingOnASilentConnection() throws Exception {
    openStream("id:i-1\nevent:connected\ndata:{}\n\n");
    EventStream events = client.events(Optional.empty());
    assertEquals(new ServerEvent.Connected("i-1"), events.next(WAIT));
    events.close();
    awaitEnd(events.reader());
  }

  @Test
  void closeEndsAReaderBlockedOnAFullQueue() throws Exception {
    StringBuilder many = new StringBuilder();
    for (int i = 1; i <= 5; i++) {
      many.append("id:i-").append(i).append("\nevent:connected\ndata:{}\n\n");
    }
    openStream(many.toString());
    EventStream events = new EventStream(client, Optional.empty(), Duration.ofSeconds(5), 2);
    long deadline = System.nanoTime() + WAIT.toNanos();
    while (events.queued() < 2 && System.nanoTime() < deadline) {
      Thread.onSpinWait();
    }
    assertEquals(2, events.queued());
    events.close();
    awaitEnd(events.reader());
  }

  @Test
  void closingTheClientClosesItsStreams() throws Exception {
    openStream("id:i-1\nevent:connected\ndata:{}\n\n");
    EventStream events = client.events(Optional.empty());
    assertEquals(new ServerEvent.Connected("i-1"), events.next(WAIT));
    client.close(); // would wait for the open exchange forever if the stream stayed open
    awaitEnd(events.reader());
  }

  @Test
  void redirectsAreNotFollowed() throws Exception {
    answers.add(new Answer(302, "text/plain", "", null));
    ServerUnreachableException e = assertThrows(ServerUnreachableException.class, () -> client.pools());
    assertTrue(e.getMessage().contains("redirected to "), e.getMessage());
    request();
    assertEquals(null, seen.poll(200, TimeUnit.MILLISECONDS), "the token went nowhere else");
  }
}
