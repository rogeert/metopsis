package com.metopsis.jobs.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.LogLevel;
import com.metopsis.jobs.EngineConfig;
import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobEngine;
import com.metopsis.jobs.JobHistory;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobLogFilter;
import com.metopsis.jobs.JobLogLine;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.JobStatus;
import com.metopsis.jobs.RetryPolicy;
import com.metopsis.jobs.contract.EngineOnStoreContract;
import com.metopsis.jobs.spec.codec.JsonPayloadCodec;
import com.metopsis.jobs.store.JobLogStore;
import com.metopsis.jobs.store.JobStore;
import com.metopsis.jobs.task.TaskContext;
import com.metopsis.jobs.task.TaskHandler;
import com.metopsis.jobs.task.TaskPayload;
import com.metopsis.jobs.task.TaskRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

/** The engine contract on PostgreSQL: every store is a separate worker's view of one database. */
@Testcontainers(disabledWithoutDocker = true)
class EngineOnPostgresTest extends EngineOnStoreContract {

  private static final AtomicInteger WORKERS = new AtomicInteger();

  /** Logs three lines under chosen loggers, then succeeds. */
  record LogsLines() implements TaskPayload {
    @Override
    public String type() {
      return "test-logs-lines";
    }
  }

  private final List<PostgresJobStore> open = new ArrayList<>();

  private static JsonPayloadCodec codec() {
    return PostgresFixture.codec()
        .register(
            "contract-work",
            Work.class,
            w -> Map.<String, Object>of("key", w.key(), "block", w.block()),
            m -> new Work((String) m.get("key"), (Boolean) m.get("block")))
        .register("test-logs-lines", LogsLines.class, p -> Map.<String, Object>of(), m -> new LogsLines());
  }

  private PostgresJobStore open(DataSource db) {
    try {
      PostgresJobStore store =
          PostgresJobStore.start(db, codec(), PostgresStoreOptions.defaults("engine-" + WORKERS.incrementAndGet()));
      open.add(store);
      return store;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /** One database per test (JUnit makes a new instance per test), shared by stores and log store. */
  private DataSource database;

  private DataSource db() {
    if (database == null) {
      database = PostgresFixture.freshDatabase();
    }
    return database;
  }

  @Override
  protected Optional<JobLogStore> logStore() {
    return Optional.of(new PostgresJobLogStore(db()));
  }

  @Override
  protected List<JobStore> stores(int n) {
    DataSource db = db();
    List<JobStore> stores = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      stores.add(open(db));
    }
    return stores;
  }

  /** Engines are closed by each test before this runs; stores only after. */
  @AfterEach
  void closeStores() {
    open.forEach(PostgresJobStore::close);
    open.clear();
  }

  private static EngineConfig config(String worker) {
    return EngineConfig.defaults()
        .withWorkerId(worker)
        .withPool("default", 3)
        .withPollInterval(Duration.ofMillis(50))
        .withLeaseDuration(Duration.ofMillis(600))
        .withProgressInterval(Duration.ZERO)
        .withShutdownGrace(Duration.ofMillis(200));
  }

  private static TaskRegistry loggingTasks() {
    return TaskRegistry.empty()
        .register(
            new TaskHandler<LogsLines>() {
              @Override
              public Class<LogsLines> payloadType() {
                return LogsLines.class;
              }

              @Override
              public void execute(LogsLines payload, TaskContext context) {
                context.log("com.metopsis.ffmpeg", LogLevel.INFO, "frame=1 fps=25");
                context.log("com.metopsis.ffmpeg", LogLevel.WARNING, "deprecated pixel format");
                context.log("com.metopsis.jobs.task.test", LogLevel.INFO, "done");
              }
            });
  }

  @Test
  void aJobOrphanedByAnotherWorkerIsRecoveredFromAnotherStore() throws Exception {
    List<JobStore> stores = stores(2);
    Instant longAgo = Instant.now().minusSeconds(60);
    Job orphan =
        Job.create(
                JobId.random(),
                Optional.empty(),
                JobSpec.of("orphan", new Work("orphan", false))
                    .withRetry(RetryPolicy.attempts(2).withBackoff(Duration.ZERO, Duration.ZERO)),
                Set.of(),
                longAgo)
            .start("crashed", longAgo, longAgo.plusSeconds(30));
    stores.get(0).insertAll(List.of(orphan));

    TaskRegistry work =
        TaskRegistry.empty()
            .register(
                new TaskHandler<Work>() {
                  @Override
                  public Class<Work> payloadType() {
                    return Work.class;
                  }

                  @Override
                  public void execute(Work payload, TaskContext context) {}
                });
    try (JobEngine engine = JobEngine.start(config("rescuer"), stores.get(1), work)) {
      Job done = engine.whenTerminal(orphan.id()).get(20, TimeUnit.SECONDS);
      assertEquals(JobStatus.SUCCEEDED, done.status());
      assertEquals(2, done.attempt());
    }
  }

  /**
   * The node that ran a job serves its own unfiltered tail; every other node serves the persisted,
   * filtered lines. The job runs in a pool only engine A has, so B is certainly not the runner.
   */
  @Test
  void theLogOfAJobRunByOneEngineIsReadFromAnotherWithTheFilterApplied() throws Exception {
    DataSource db = db();
    PostgresJobStore storeA = open(db);
    PostgresJobStore storeB = open(db);
    PostgresJobLogStore logs = new PostgresJobLogStore(db);
    JobHistory history =
        JobHistory.none().withLogs(logs, JobLogFilter.parse("info", Map.of("com.metopsis.ffmpeg", "warn")));

    try (JobEngine a = JobEngine.start(config("worker-a").withPool("logs", 1), storeA, loggingTasks(), history);
        JobEngine b = JobEngine.start(config("worker-b"), storeB, loggingTasks(), history)) {
      Job job = a.submit(JobSpec.of("logger", new LogsLines()).withPool("logs"));
      assertEquals(JobStatus.SUCCEEDED, b.whenTerminal(job.id()).get(20, TimeUnit.SECONDS).status());

      // the writer persists asynchronously: wait until the last expected lines are there
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
      List<String> viaB = List.of();
      while (System.nanoTime() < deadline) {
        viaB = b.log(job.id(), 0).stream().map(JobLogLine::message).toList();
        if (viaB.contains("done") && viaB.contains("deprecated pixel format")) {
          break;
        }
        Thread.sleep(20);
      }
      assertTrue(viaB.contains("deprecated pixel format"), viaB.toString());
      assertTrue(viaB.contains("done"), viaB.toString());
      assertFalse(viaB.contains("frame=1 fps=25"), "info of com.metopsis.ffmpeg must be filtered: " + viaB);
      assertEquals(viaB, logs.read(job.id(), 0, 100).stream().map(JobLogLine::message).toList());

      // the runner keeps everything in its tail
      List<String> viaA = a.log(job.id(), 0).stream().map(JobLogLine::message).toList();
      assertTrue(viaA.contains("frame=1 fps=25"), viaA.toString());
    }
  }
}
