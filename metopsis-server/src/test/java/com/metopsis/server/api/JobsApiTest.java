package com.metopsis.server.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.metopsis.server.api.view.CancellationView;
import com.metopsis.server.api.view.JobState;
import com.metopsis.server.api.view.JobView;
import com.metopsis.server.api.view.LogLineView;
import com.metopsis.server.api.view.PoolView;
import com.metopsis.server.api.view.SubmissionView;
import com.metopsis.server.api.view.ValidationView;
import com.metopsis.engine.Job;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobQuery;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.task.WriteFileTask;
import com.metopsis.server.TestSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {"metopsis.engine.poll-interval=50ms", "metopsis.engine.shutdown-grace=200ms"})
@AutoConfigureMockMvc
@EnabledIf("com.metopsis.server.TestSupport#ffmpegAvailable")
class JobsApiTest {

  private static final Path DIR = TestSupport.tempDirectory();
  private static final MediaType YAML = MediaType.parseMediaType("application/yaml");

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("metopsis.server.jobs-directory", DIR::toString);
  }

  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  @Autowired JobEngine engine;

  private MockHttpServletResponse call(RequestBuilder request) throws Exception {
    return mvc.perform(request).andReturn().getResponse();
  }

  private <T> T read(MockHttpServletResponse response, Class<T> type) throws Exception {
    return json.readValue(response.getContentAsString(), type);
  }

  private <T> T read(MockHttpServletResponse response, TypeReference<T> type) throws Exception {
    return json.readValue(response.getContentAsString(), type);
  }

  private Job awaitTerminal(String id) throws Exception {
    return engine.whenTerminal(JobId.parse(id)).get(30, TimeUnit.SECONDS);
  }

  private void awaitRunning(String id) throws InterruptedException {
    long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
    while (engine.find(JobId.parse(id)).orElseThrow().status() != JobStatus.RUNNING) {
      assertTrue(System.nanoTime() < deadline, "job did not start");
      Thread.sleep(20);
    }
  }

  @Test
  void submittedYamlRunsAndExposesStateTaskAndLog() throws Exception {
    MockHttpServletResponse created = call(post("/api/jobs").contentType(YAML).content(TestSupport.encodeJob("api", "gen")));
    assertEquals(201, created.getStatus(), created.getContentAsString());
    SubmissionView submission = read(created, SubmissionView.class);
    assertEquals("api", submission.group());
    String id = submission.jobs().getFirst().id();

    assertEquals(JobStatus.SUCCEEDED, awaitTerminal(id).status(), () -> engine.find(JobId.parse(id)).toString());
    assertTrue(Files.size(DIR.resolve("out/gen.mp4")) > 0);

    JobView job = read(call(get("/api/jobs/{id}", id)), JobView.class);
    assertEquals(JobState.SUCCEEDED, job.status());
    assertEquals("ffmpeg", job.task().type());
    assertTrue(((List<?>) job.task().payload().get("arguments")).contains("testsrc2=size=320x240:rate=25:duration=1"));
    assertEquals(Map.of("job", "gen", "type", "ffmpeg"), job.labels());
    assertTrue(job.finishedAt() != null && job.startedAt() != null);

    List<JobView> listed =
        read(call(get("/api/jobs").param("status", "SUCCEEDED").param("group", "api").param("label", "job=gen")), new TypeReference<>() {});
    assertTrue(listed.stream().anyMatch(j -> j.id().equals(id)), listed.toString());

    List<LogLineView> log = read(call(get("/api/jobs/{id}/log", id)), new TypeReference<>() {});
    // the engine logs "attempt 1 started" first, then the task logs its command
    LogLineView command = log.stream().filter(l -> l.logger().equals("com.metopsis.engine.task.ffmpeg")).findFirst().orElseThrow();
    assertTrue(command.message().startsWith("ffmpeg -f lavfi -i testsrc2"), command.message());
    assertEquals("com.metopsis.engine", log.getFirst().logger());
    assertEquals(List.of(), read(call(get("/api/jobs/{id}/log", id).param("after", Long.toString(log.getLast().sequence()))),
        new TypeReference<List<LogLineView>>() {}));
  }

  @Test
  void aBatchWaitsForAJobOfAnotherAndStartsAtItsTime() throws Exception {
    // a batch that runs until cancelled: the one waiting for it must not start meanwhile
    String first = read(call(post("/api/jobs").contentType(YAML).content(TestSupport.endlessJob("first"))), SubmissionView.class).jobs().getFirst().id();
    awaitRunning(first);
    Instant start = Instant.now().plusSeconds(2).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
    String waiting = """
        apiVersion: metopsis/v1
        kind: JobBatch
        group: second
        defaults:
          startAt: %s
          after: [{ group: first, job: endless }]
        jobs:
          - id: probe
            task: { type: ffmpeg, args: [-f, lavfi, -i, "testsrc2=duration=1", -f, "null", "-"] }
        """.formatted(start);
    MockHttpServletResponse created = call(post("/api/jobs").contentType(YAML).content(waiting));
    assertEquals(201, created.getStatus(), created.getContentAsString());
    JobView second = read(created, SubmissionView.class).jobs().getFirst();
    assertEquals(JobState.WAITING, second.status());
    assertEquals(List.of(first), second.dependsOn(), "the other batch's job");
    assertEquals(start, second.startAt());

    // the job waited for is cancelled: the waiting batch is skipped
    call(post("/api/jobs/{id}/cancel", first));
    assertEquals(JobStatus.SKIPPED, awaitTerminal(second.id()).status());

    // a scheduled start alone: queued, not claimable before its time
    String later = TestSupport.encodeJob("later", "later").replace("  - id: later", "  - id: later\n    startAt: " + start.plusSeconds(1));
    JobView queued = read(call(post("/api/jobs").contentType(YAML).content(later)), SubmissionView.class).jobs().getFirst();
    assertEquals(JobState.QUEUED, queued.status());
    assertEquals(start.plusSeconds(1), queued.notBefore());
    Job done = awaitTerminal(queued.id());
    assertEquals(JobStatus.SUCCEEDED, done.status());
    assertTrue(!done.startedAt().orElseThrow().isBefore(start.plusSeconds(1)), done.startedAt().toString());

    // a job of another batch that does not exist is a problem at its entry, before anything runs
    MockHttpServletResponse missing = call(post("/api/jobs:validate").contentType(YAML).content(waiting.replace("job: endless", "job: nope")));
    assertEquals(400, missing.getStatus());
    assertTrue(missing.getContentAsString().contains("jobs[probe].after[0]"), missing.getContentAsString());
    assertTrue(missing.getContentAsString().contains("batch 'first' has no job 'nope'; its jobs: endless"), missing.getContentAsString());
  }

  @Test
  void validateAcceptsJsonAndSubmitsNothing() throws Exception {
    String jsonFile = """
        {"apiVersion": "metopsis/v1", "kind": "JobBatch", "group": "dry",
         "jobs": [{"id": "x", "task": {"type": "ffmpeg", "args": ["-f", "lavfi", "-i", "testsrc2=duration=1", "-f", "null", "-"]}}]}
        """;
    int before = engine.query(JobQuery.all()).size();
    MockHttpServletResponse response = call(post("/api/jobs:validate").contentType(MediaType.APPLICATION_JSON).content(jsonFile));
    assertEquals(200, response.getStatus(), response.getContentAsString());
    ValidationView validation = read(response, ValidationView.class);
    assertEquals("dry", validation.group());
    assertEquals("x", validation.jobs().getFirst().key());
    assertEquals(before, engine.query(JobQuery.all()).size());
  }

  @Test
  void invalidJobFilesListEveryProblemWithItsPath() throws Exception {
    String bad = """
        apiVersion: metopsis/v2
        kind: JobBatch
        jobs:
          - id: a
            task: { type: ffmpeg }
        """;
    MockHttpServletResponse response = call(post("/api/jobs").contentType(YAML).content(bad));
    assertEquals(400, response.getStatus());
    assertEquals("application/problem+json", response.getContentType());
    Map<String, Object> problem = read(response, new TypeReference<>() {});
    List<Map<String, String>> problems = json.convertValue(problem.get("problems"), new TypeReference<>() {});
    assertTrue(problems.size() >= 2, problems.toString());
    assertTrue(problems.stream().allMatch(p -> p.get("path") != null && p.get("message") != null), problems.toString());
    assertTrue(problems.stream().anyMatch(p -> p.get("path").equals("apiVersion")), problems.toString());
    assertTrue(problems.stream().anyMatch(p -> p.get("path").equals("jobs[0].task.args")), problems.toString());
  }

  @Test
  void theServerEnvironmentIsNotReadableButRequestVariablesAre() throws Exception {
    // values with ${...} inside flow lists must be quoted (TestSupport quotes the output)
    String file = TestSupport.encodeJob("vars", "clip").replace("\"out/clip.mp4\"", "\"out/${name}.mp4\"");
    MockHttpServletResponse withEnv = call(post("/api/jobs:validate").contentType(YAML).content(file.replace("${name}", "${env:PATH}")));
    assertEquals(400, withEnv.getStatus());
    assertTrue(withEnv.getContentAsString().contains("environment variable 'PATH' is not defined"), withEnv.getContentAsString());

    MockHttpServletResponse withVar = call(post("/api/jobs:validate").contentType(YAML).content(file).param("var", "name=clip"));
    assertEquals(200, withVar.getStatus(), withVar.getContentAsString());
    assertEquals(400, call(post("/api/jobs:validate").contentType(YAML).content(file).param("var", "oops")).getStatus());
  }

  @Test
  void cancelRetryAndGroupCancel() throws Exception {
    SubmissionView submission = read(call(post("/api/jobs").contentType(YAML).content(TestSupport.endlessJob("live"))), SubmissionView.class);
    String id = submission.jobs().getFirst().id();
    awaitRunning(id);

    MockHttpServletResponse running = call(post("/api/jobs/{id}/retry", id));
    assertEquals(409, running.getStatus(), "a running job cannot be retried");

    assertEquals(200, call(post("/api/jobs/{id}/cancel", id)).getStatus());
    assertEquals(JobStatus.CANCELLED, awaitTerminal(id).status());
    assertEquals(409, call(post("/api/jobs/{id}/cancel", id)).getStatus(), "already finished");

    MockHttpServletResponse retried = call(post("/api/jobs/{id}/retry", id));
    assertEquals(201, retried.getStatus());
    JobView copy = read(retried, JobView.class);
    assertNotEquals(id, copy.id());
    assertEquals("live", copy.group());
    awaitRunning(copy.id());

    assertEquals(new CancellationView(1), read(call(post("/api/groups/{group}/cancel", "live")), CancellationView.class));
    assertEquals(JobStatus.CANCELLED, awaitTerminal(copy.id()).status());
  }

  @Test
  void aJobForAPoolThisServerDoesNotHaveIsABadRequest() throws Exception {
    String file = TestSupport.encodeJob("pools", "gpu").replace("    retry:", "    pool: gpu\n    retry:");
    MockHttpServletResponse response = call(post("/api/jobs").contentType(YAML).content(file));
    assertEquals(400, response.getStatus(), response.getContentAsString());
    assertTrue(response.getContentAsString().contains("Unknown pool 'gpu'"), response.getContentAsString());
  }

  @Test
  void badIdsAndParameters() throws Exception {
    assertEquals(404, call(get("/api/jobs/{id}", JobId.random().toString())).getStatus());
    assertEquals(400, call(get("/api/jobs/{id}", "not-a-uuid")).getStatus());
    assertEquals(400, call(get("/api/jobs").param("limit", "0")).getStatus());
    assertEquals(400, call(get("/api/jobs").param("status", "DANCING")).getStatus());
    assertEquals(400, call(get("/api/jobs").param("label", "novalue")).getStatus());
  }

  @Test
  void poolsAndHealth() throws Exception {
    List<PoolView> pools = read(call(get("/api/pools")), new TypeReference<>() {});
    assertTrue(pools.stream().anyMatch(p -> p.name().equals("default") && p.capacity() > 0), pools.toString());

    MockHttpServletResponse health = call(get("/actuator/health"));
    assertEquals(200, health.getStatus());
    Map<String, Object> body = read(health, new TypeReference<>() {});
    assertEquals("UP", ((Map<?, ?>) ((Map<?, ?>) body.get("components")).get("metopsis")).get("status"), body.toString());
  }

  @Test
  void pagingWithBeforeWalksTheWholeListingWithoutRepeatsAndRejectsUnknownCursors() throws Exception {
    for (int i = 0; i < 4; i++) {
      engine.submit(JobSpec.of("page-" + i, new WriteFileTask(DIR.resolve("page-" + i + ".txt"), "x")));
    }
    List<String> everything = ids(call(get("/api/jobs").param("limit", "1000")));
    assertTrue(everything.size() >= 4, everything.toString());

    List<String> paged = new java.util.ArrayList<>();
    List<String> page = ids(call(get("/api/jobs").param("limit", "3")));
    while (!page.isEmpty()) {
      paged.addAll(page);
      page = ids(call(get("/api/jobs").param("limit", "3").param("before", page.getLast())));
    }
    assertEquals(everything, paged);

    MockHttpServletResponse unknown = call(get("/api/jobs").param("before", JobId.random().toString()));
    assertEquals(400, unknown.getStatus());
    assertTrue(unknown.getContentAsString().contains("start again from the newest"), unknown.getContentAsString());
    assertEquals(400, call(get("/api/jobs").param("before", "nope")).getStatus());
  }

  private List<String> ids(MockHttpServletResponse response) throws Exception {
    assertEquals(200, response.getStatus(), response.getContentAsString());
    List<JobView> jobs = read(response, new TypeReference<>() {});
    return jobs.stream().map(JobView::id).toList();
  }
}
