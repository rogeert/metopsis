package com.metopsis.jobs.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.contract.ContractPayloads;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

@SuppressWarnings("try") // subscriptions are closed by try-with-resources without being referenced
@Testcontainers(disabledWithoutDocker = true)
class ChangeFeedTest {

  private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
  private static final Duration LEASE = Duration.ofSeconds(10);
  private static final AtomicInteger WORKERS = new AtomicInteger();

  private final List<PostgresJobStore> open = new ArrayList<>();

  @AfterEach
  void closeStores() {
    open.forEach(PostgresJobStore::close);
    open.clear();
  }

  private PostgresJobStore open(DataSource dataSource, String workerId) throws InterruptedException {
    PostgresJobStore store =
        PostgresJobStore.start(
            dataSource, PostgresFixture.codec(), PostgresStoreOptions.defaults(workerId).withFeedCheck(Duration.ofSeconds(1)));
    open.add(store);
    return store;
  }

  private static String workerId(String role) {
    return role + "-" + WORKERS.incrementAndGet();
  }

  private static Job newJob(String name) {
    return Job.create(JobId.random(), Optional.empty(), JobSpec.of(name, new ContractPayloads.Noop(name)), Set.of(), T0);
  }

  private static void await(BooleanSupplier condition, String what) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() > deadline) {
        throw new AssertionError("Timed out waiting for " + what);
      }
      Thread.sleep(10);
    }
  }

  @Test
  void anotherWorkerSeesInsertsAndUpdates() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    PostgresJobStore a = open(db, workerId("a"));
    PostgresJobStore b = open(db, workerId("b"));
    List<String> seen = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch done = new CountDownLatch(1);
    Job job = newJob("job");
    try (AutoCloseable ignored =
        b.subscribe(
            (before, after) -> {
              if (after.id().equals(job.id())) {
                seen.add(before.map(j -> j.status().name()).orElse("none") + ">" + after.status());
                if (after.status().isTerminal()) {
                  done.countDown();
                }
              }
            })) {
      a.insertAll(List.of(job));
      Job running = job.start("a", T0, T0.plus(LEASE));
      assertTrue(a.compareAndSet(job, running));
      assertTrue(a.compareAndSet(running, running.succeed(T0.plusSeconds(1))));
      assertTrue(done.await(20, TimeUnit.SECONDS), "terminal change not delivered");
    }
    // the feed may coalesce, but a snapshot is always followed by one that is newer; the first
    // delivery has no previous snapshot and the last ends in SUCCEEDED
    assertTrue(seen.getFirst().startsWith("none>"), seen.toString());
    assertTrue(seen.getLast().endsWith(">SUCCEEDED"), seen.toString());
  }

  @Test
  void fiveHundredWritesReachAnotherWorkerInOrderEndingAtTheLast() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    PostgresJobStore a = open(db, workerId("a"));
    PostgresJobStore b = open(db, workerId("b"));
    List<Long> versions = Collections.synchronizedList(new ArrayList<>());
    Job job = newJob("busy");
    long lastVersion = 500;
    CountDownLatch last = new CountDownLatch(1);
    try (AutoCloseable ignored =
        b.subscribe(
            (before, after) -> {
              if (after.id().equals(job.id())) {
                versions.add(after.version());
                if (after.version() == lastVersion) {
                  last.countDown();
                }
              }
            })) {
      a.insertAll(List.of(job));
      Job current = job.start("a", T0, T0.plus(LEASE));
      assertTrue(a.compareAndSet(job, current));
      for (int i = 2; i <= lastVersion; i++) {
        Job next = current.renewLease(T0.plusSeconds(i), T0.plusSeconds(i).plus(LEASE));
        assertTrue(a.compareAndSet(current, next));
        current = next;
      }
      assertEquals(lastVersion, current.version());
      assertTrue(last.await(30, TimeUnit.SECONDS), "last version not delivered; got " + versions);
    }
    for (int i = 1; i < versions.size(); i++) {
      assertTrue(versions.get(i) > versions.get(i - 1), "out of order: " + versions);
    }
    assertEquals(lastVersion, versions.getLast());
    assertEquals(Optional.of(lastVersion), b.find(job.id()).map(Job::version));
  }

  @Test
  void aFeedKilledByTheServerResyncsWithoutDuplicates() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    String bId = workerId("b");
    PostgresJobStore a = open(db, workerId("a"));
    PostgresJobStore b = open(db, bId);
    List<Long> versions = Collections.synchronizedList(new ArrayList<>());
    Job job = newJob("survivor");
    long lastVersion = 11;
    CountDownLatch last = new CountDownLatch(1);
    try (AutoCloseable ignored =
        b.subscribe(
            (before, after) -> {
              if (after.id().equals(job.id())) {
                versions.add(after.version());
                if (after.version() == lastVersion) {
                  last.countDown();
                }
              }
            })) {
      a.insertAll(List.of(job));
      Job current = job.start("a", T0, T0.plus(LEASE));
      assertTrue(a.compareAndSet(job, current));
      await(() -> versions.contains(1L), "version 1 on B");
      assertTrue(b.isChangeFeedConnected());

      PostgresFixture.terminateFeed(db, bId);
      await(() -> !b.isChangeFeedConnected(), "B noticing its feed died");

      // written while B has no feed (or just after it came back): resync must cover it either way
      for (int i = 2; i <= lastVersion; i++) {
        Job next = current.renewLease(T0.plusSeconds(i), T0.plusSeconds(i).plus(LEASE));
        assertTrue(a.compareAndSet(current, next));
        current = next;
      }
      assertTrue(last.await(30, TimeUnit.SECONDS), "last version not delivered after the outage; got " + versions);
      await(b::isChangeFeedConnected, "B's feed reconnecting");
    }
    for (int i = 1; i < versions.size(); i++) {
      assertTrue(versions.get(i) > versions.get(i - 1), "duplicate or out of order: " + versions);
    }
    assertEquals(lastVersion, versions.getLast());
  }

  @Test
  void aFreshInstanceFindsEverythingAndOnlyHearsLaterChanges() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    PostgresJobStore first = open(db, workerId("first"));
    Job old = newJob("old");
    Job other = newJob("other");
    first.insertAll(List.of(old, other));
    Job running = old.start("first", T0, T0.plus(LEASE));
    assertTrue(first.compareAndSet(old, running));
    first.close();

    PostgresJobStore fresh = open(db, workerId("fresh"));
    assertEquals(Optional.of(running), fresh.find(old.id()));
    assertEquals(Optional.of(other), fresh.find(other.id()));

    List<Long> versions = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch done = new CountDownLatch(1);
    try (AutoCloseable ignored =
        fresh.subscribe(
            (before, after) -> {
              versions.add(after.version());
              if (after.id().equals(old.id()) && after.status().isTerminal()) {
                done.countDown();
              }
            })) {
      PostgresJobStore writer = open(db, workerId("writer"));
      assertTrue(writer.compareAndSet(running, running.succeed(T0.plusSeconds(1))));
      assertTrue(done.await(20, TimeUnit.SECONDS));
    }
    assertEquals(List.of(2L), versions, "existing jobs must not be replayed as events");
  }

  @Test
  void closingTheStoreEndsItsFeedConnection() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    String id = workerId("closing");
    PostgresJobStore store = open(db, id);
    assertTrue(store.isChangeFeedConnected());
    assertEquals(1, PostgresFixture.feedBackends(db, id));

    store.close();
    assertFalse(store.isChangeFeedConnected());
    await(
        () -> {
          try {
            return PostgresFixture.feedBackends(db, id) == 0;
          } catch (SQLException e) {
            throw new IllegalStateException(e);
          }
        },
        "the feed backend to disappear");
  }
}
