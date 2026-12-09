package com.metopsis.jobs.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.metopsis.core.command.LogLevel;
import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobLogLine;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.contract.ContractPayloads;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class PostgresJobLogStoreTest {

  private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");

  private DataSource db;
  private PostgresJobStore jobs;
  private PostgresJobLogStore logs;

  private Job newJob() throws InterruptedException {
    if (db == null) {
      db = PostgresFixture.freshDatabase();
      jobs = PostgresJobStore.start(db, PostgresFixture.codec(), PostgresStoreOptions.defaults("log-test"));
      logs = new PostgresJobLogStore(db);
    }
    Job job = Job.create(JobId.random(), Optional.empty(), JobSpec.of("j", new ContractPayloads.Noop("j")), Set.of(), T0);
    jobs.insertAll(List.of(job));
    return job;
  }

  @AfterEach
  void close() {
    if (jobs != null) {
      jobs.close();
    }
  }

  private static JobLogLine line(long sequence, String message) {
    return new JobLogLine(sequence, T0.plusSeconds(sequence), 1, LogLevel.WARNING, "com.metopsis.ffmpeg", message);
  }

  @Test
  void appendedLinesReadBackOldestFirst() throws Exception {
    Job job = newJob();
    logs.append(job.id(), List.of(line((1L << 32) + 2, "second\u0000!"), line((1L << 32) + 1, "first")));
    assertEquals(
        List.of(line((1L << 32) + 1, "first"), line((1L << 32) + 2, "second!")), logs.read(job.id(), 0, 100));
  }

  @Test
  void appendingTheSameBatchTwiceStoresItOnce() throws Exception {
    Job job = newJob();
    List<JobLogLine> batch = List.of(line(1, "a"), line(2, "b"));
    logs.append(job.id(), batch);
    logs.append(job.id(), List.of(line(2, "b"), line(3, "c")));
    logs.append(job.id(), batch);
    assertEquals(List.of(line(1, "a"), line(2, "b"), line(3, "c")), logs.read(job.id(), 0, 100));
  }

  @Test
  void readsPageByAfterAndLimit() throws Exception {
    Job job = newJob();
    logs.append(job.id(), List.of(line(1, "a"), line(2, "b"), line(3, "c"), line(4, "d")));
    assertEquals(List.of(line(1, "a"), line(2, "b")), logs.read(job.id(), 0, 2));
    assertEquals(List.of(line(3, "c"), line(4, "d")), logs.read(job.id(), 2, 2));
    assertEquals(List.of(), logs.read(job.id(), 4, 2));
    assertEquals(List.of(), logs.read(JobId.random(), 0, 2));
  }

  @Test
  void linesOfAnUnknownJobAreDropped() throws Exception {
    newJob();
    JobId ghost = JobId.random();
    logs.append(ghost, List.of(line(1, "a")));
    assertEquals(List.of(), logs.read(ghost, 0, 10));
  }

  @Test
  void purgingAJobTakesItsLogWithIt() throws Exception {
    Job job = newJob();
    Job running = job.start("w", T0, T0.plusSeconds(10));
    jobs.compareAndSet(job, running);
    jobs.compareAndSet(running, running.succeed(T0.plusSeconds(1)));
    logs.append(job.id(), List.of(line(1, "a")));
    assertEquals(1, logs.read(job.id(), 0, 10).size());
    assertEquals(1, jobs.deleteFinishedBefore(T0.plusSeconds(60), 10));
    assertEquals(List.of(), logs.read(job.id(), 0, 10));
  }
}
