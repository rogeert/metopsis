package com.metopsis.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.metopsis.api.CancellationView;
import com.metopsis.api.JobState;
import com.metopsis.api.JobView;
import com.metopsis.api.SubmissionView;
import com.metopsis.server.MetopsisServerApplication;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shaded {@code metopsis.jar}, run as a process in client mode against the real server: what a
 * user types, end to end (contexts, submit and wait, list, logs, cancel, retry, errors).
 */
class ClientIT {

  private static ConfigurableApplicationContext server;
  private static String url;
  private static Path jobs;
  private static Path work;
  private static Path jar;
  private static final JsonMapper JSON = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

  /** A finished CLI run. */
  record Run(int exit, String out, String err) {
    @Override
    public String toString() {
      return "exit " + exit + "\n--- stdout\n" + out + "--- stderr\n" + err;
    }
  }

  @BeforeAll
  static void start() throws IOException {
    TestMedia.binary(); // skips without FFmpeg
    String property = System.getProperty("metopsis.cli.jar", "");
    jar = Path.of(property);
    assumeTrue(!property.isBlank() && Files.isRegularFile(jar), "metopsis.jar not built (run the full reactor): " + property);
    work = Files.createDirectories(TestMedia.workDir().resolve("client"));
    jobs = Files.createDirectories(work.resolve("server"));
    server = new SpringApplication(MetopsisServerApplication.class)
        .run("--server.port=0", "--metopsis.server.jobs-directory=" + jobs, "--metopsis.engine.shutdown-grace=1s");
    url = "http://localhost:" + server.getEnvironment().getProperty("local.server.port");
  }

  @AfterAll
  static void stop() {
    if (server != null) {
      server.close();
    }
  }

  /** A CLI process still running; its output goes to files that can be read meanwhile. */
  record Started(Process process, Path out, Path err, String args) {
    Run finish() throws IOException, InterruptedException {
      if (!process.waitFor(90, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new AssertionError("metopsis " + args + " did not finish");
      }
      return new Run(process.exitValue(), read(out), read(err));
    }
  }

  static Run cli(String... args) throws IOException, InterruptedException {
    return start(args).finish();
  }

  static Started start(String... args) throws IOException {
    List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-jar", jar.toString()));
    command.addAll(List.of(args));
    Path out = Files.createTempFile(work, "out", ".txt");
    Path err = Files.createTempFile(work, "err", ".txt");
    ProcessBuilder builder = new ProcessBuilder(command).redirectOutput(out.toFile()).redirectError(err.toFile());
    Map<String, String> env = builder.environment();
    env.keySet().removeIf(k -> k.startsWith("METOPSIS_") && !k.equals("METOPSIS_FFMPEG_HOME"));
    env.put("METOPSIS_CONFIG", work.resolve("config.yaml").toString());
    return new Started(builder.start(), out, err, String.join(" ", args));
  }

  private static String read(Path file) throws IOException {
    return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
  }

  private static Path jobFile(String name, String yaml) throws IOException {
    return Files.writeString(work.resolve(name), yaml);
  }

  private static final String CLIP = """
      apiVersion: metopsis/v1
      kind: JobBatch
      group: it-cli
      jobs:
        - id: clip
          task:
            type: ffmpeg
            args: [-f, lavfi, -i, "testsrc2=size=320x240:rate=25:duration=1", -c:v, libx264, -preset, ultrafast, -y, out/cli.mp4]
            createDirectories: [out]
            mediaDuration: 1s
      """;

  @Test
  void aUserSessionAgainstTheServer() throws Exception {
    Run r = cli("config", "set-context", "it", "--server", url, "--use");
    assertEquals(0, r.exit(), r::toString);

    // dry run: planned on the server, nothing submitted
    r = cli("jobs", "submit", "-f", jobFile("clip.yaml", CLIP).toString(), "--dry-run");
    assertEquals(0, r.exit(), r::toString);
    assertTrue(r.out().endsWith("1 job(s) in group it-cli, pools [default]:\n  clip  [default]\nValid; nothing submitted.\n"), r::toString);

    // submit and wait: transitions on stdout, exit 0
    r = cli("jobs", "submit", "-f", work.resolve("clip.yaml").toString(), "--wait");
    assertEquals(0, r.exit(), r::toString);
    assertTrue(r.out().startsWith("Submitted 1 job(s) in group it-cli:\nID"), r::toString);
    assertTrue(r.out().matches("(?s).*\n(✓|OK) clip  \\d+:\\d\\d\n1 succeeded\n"), r::toString);
    assertTrue(Files.size(jobs.resolve("out/cli.mp4")) > 0, "relative paths resolve in the server's jobs directory");

    // list as JSON, through the current context
    r = cli("jobs", "list", "--group", "it-cli", "--status", "succeeded", "-o", "json");
    assertEquals(0, r.exit(), r::toString);
    List<JobView> listed = JSON.readValue(r.out(), new TypeReference<>() {});
    assertEquals(1, listed.size(), r::toString);
    String id = listed.getFirst().id();

    r = cli("jobs", "logs", id);
    assertEquals(0, r.exit(), r::toString);
    assertTrue(r.out().startsWith("[engine] attempt 1 started on "), r::toString);
    assertTrue(r.out().contains("\n[ffmpeg] ffmpeg -f lavfi -i testsrc2"), r::toString);

    r = cli("jobs", "get", id);
    assertEquals(0, r.exit(), r::toString);
    assertTrue(r.out().contains("\nStatus      SUCCEEDED\n"), r::toString);

    r = cli("jobs", "retry", id, "--wait");
    assertEquals(0, r.exit(), r::toString);
    assertTrue(r.out().startsWith("Resubmitted clip as "), r::toString);
    assertTrue(r.out().matches("(?s).*\n(✓|OK) clip  \\d+:\\d\\d\n"), r::toString);

    r = cli("pools", "-o", "yaml");
    assertEquals(0, r.exit(), r::toString);
    assertTrue(r.out().contains("- name: default\n"), r::toString);
  }

  @Test
  void failuresAndErrorsHaveTheirExitCodes() throws Exception {
    String failing = CLIP.replace("group: it-cli", "group: it-cli-fail").replace("-c:v, libx264", "-c:v, no_such_encoder");
    Run r = cli("jobs", "submit", "--server", url, "-f", jobFile("fail.yaml", failing).toString(), "--wait", "-o", "json");
    assertEquals(1, r.exit(), r::toString);
    List<JobView> done = JSON.readValue(r.out(), new TypeReference<>() {});
    assertEquals(JobState.FAILED, done.getFirst().status(), "stdout is only the JSON result");
    assertTrue(r.err().endsWith("1 failed\n"), "transitions go to stderr with -o json: " + r);

    r = cli("jobs", "submit", "--server", url, "-f", jobFile("bad.yaml", "apiVersion: metopsis/v2\nkind: JobBatch\njobs: []\n").toString());
    assertEquals(2, r.exit(), r::toString);
    assertTrue(r.err().contains("\n  apiVersion: "), r::toString);

    r = cli("jobs", "get", "--server", url, "00000000-0000-0000-0000-000000000000");
    assertEquals(2, r.exit(), r::toString);
  }

  @Test
  void cancelAndRetry() throws Exception {
    String endless = """
        apiVersion: metopsis/v1
        kind: JobBatch
        group: it-cli-live
        jobs:
          - id: endless
            retry: { attempts: 1 }
            task:
              type: ffmpeg
              args: [-re, -f, lavfi, -i, "testsrc2=size=320x240:rate=25", -c:v, libx264, -preset, ultrafast, -f, "null", "-"]
        """;
    Run r = cli("jobs", "submit", "--server", url, "-f", jobFile("endless.yaml", endless).toString(), "-o", "json");
    assertEquals(0, r.exit(), r::toString);
    String id = JSON.readValue(r.out(), SubmissionView.class).jobs().getFirst().id();

    // logs -f streams while the job runs, and ends by itself once it is cancelled
    Started follow = start("jobs", "logs", "--server", url, id, "-f");
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (!read(follow.out()).contains("ffmpeg -re")) {
      assertTrue(System.nanoTime() < until && follow.process().isAlive(), "logs -f printed nothing while the job ran: " + read(follow.err()));
      Thread.sleep(100);
    }

    r = cli("jobs", "cancel", "--server", url, id, "-o", "json");
    assertEquals(0, r.exit(), r::toString);
    r = cli("jobs", "cancel", "--server", url, id);
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (r.exit() == 0 && System.nanoTime() < deadline) { // a running job finishes cancelling shortly
      Thread.sleep(200);
      r = cli("jobs", "cancel", "--server", url, id);
    }
    assertEquals(2, r.exit(), "a finished job cannot be cancelled again: " + r);
    assertTrue(r.err().contains("has already finished"), r::toString);
    Run followed = follow.finish();
    assertEquals(0, followed.exit(), followed::toString);
    assertTrue(followed.out().contains("[ffmpeg] ffmpeg -re -f lavfi"), followed::toString);

    r = cli("jobs", "retry", "--server", url, id, "-o", "json");
    assertEquals(0, r.exit(), r::toString);
    JobView copy = JSON.readValue(r.out(), JobView.class);
    assertNotEquals(id, copy.id());

    r = cli("jobs", "cancel", "--server", url, "--group", "it-cli-live", "-o", "json");
    assertEquals(0, r.exit(), r::toString);
    assertEquals(new CancellationView(1), JSON.readValue(r.out(), CancellationView.class));
  }
}
