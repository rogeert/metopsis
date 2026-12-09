package com.metopsis.jobs.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.core.command.LogLevel;
import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobLogLine;
import com.metopsis.jobs.JobQuery;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.contract.ContractPayloads;
import com.metopsis.jobs.postgres.internal.ChangeFeed;
import com.metopsis.jobs.postgres.internal.JobRows;
import com.metopsis.jobs.store.ClaimRequest;
import java.sql.Connection;
import java.sql.PreparedStatement;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Failure modes of the store and its change feed: bad rows, pooled connections, a late database. */
@SuppressWarnings("try") // subscriptions are closed by try-with-resources without being referenced
@Testcontainers(disabledWithoutDocker = true)
class PostgresRobustnessTest {

  private static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
  private static final Duration LEASE = Duration.ofSeconds(10);

  private final List<AutoCloseable> open = new ArrayList<>();
  private int workers;

  @AfterEach
  void close() throws Exception {
    for (AutoCloseable closeable : open) {
      closeable.close();
    }
  }

  private final java.util.Map<PostgresJobStore, String> ids = new java.util.HashMap<>();

  private PostgresJobStore open(DataSource db) throws InterruptedException {
    String workerId = "robust-" + ++workers + "-" + System.nanoTime();
    PostgresJobStore store =
        PostgresJobStore.start(
            db, PostgresFixture.codec(), PostgresStoreOptions.defaults(workerId).withFeedCheck(Duration.ofSeconds(1)));
    ids.put(store, workerId);
    open.add(store::close);
    return store;
  }

  private static Job job(String name, int priority) {
    return Job.create(
        JobId.random(), Optional.empty(), JobSpec.of(name, new ContractPayloads.Noop(name)).withPriority(priority), Set.of(), T0);
  }

  private static ClaimRequest claim() {
    return new ClaimRequest("w", Set.of(JobSpec.DEFAULT_POOL), T0, LEASE, Duration.ZERO);
  }

  private static void update(DataSource db, String sql, Object... params) throws SQLException {
    try (Connection c = db.getConnection();
        PreparedStatement ps = c.prepareStatement(sql)) {
      for (int i = 0; i < params.length; i++) {
        ps.setObject(i + 1, params[i]);
      }
      ps.executeUpdate();
    }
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

  // ---- a row this version cannot decode -------------------------------------------------------

  @Test
  void aRowOfAnUnknownTaskTypeNeitherBreaksTheFeedNorBlocksClaimsAndListings() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    PostgresJobStore writer = open(db);
    Job poison = job("poison", 90); // would be claimed first
    Job good = job("good", 10);
    writer.insertAll(List.of(poison, good));
    update(db, "UPDATE metopsis_job SET payload_type = 'nope' WHERE id = ?", poison.id().value());

    // a node starting now seeds from a table holding the bad row
    PostgresJobStore reader = open(db);
    assertTrue(reader.isChangeFeedConnected());
    assertEquals(Optional.empty(), reader.find(poison.id()));
    assertEquals(List.of(good.id()), reader.query(JobQuery.all()).stream().map(Job::id).toList());

    List<JobId> seen = Collections.synchronizedList(new ArrayList<>());
    try (AutoCloseable ignored = reader.subscribe((before, after) -> seen.add(after.id()))) {
      Job claimed = reader.claim(claim()).orElseThrow();
      assertEquals(good.id(), claimed.id(), "the undecodable job must not block the claim");
      assertEquals(Optional.empty(), reader.claim(claim()));

      // a new change of the bad row fires a notification; the feed skips it and goes on
      update(db, "UPDATE metopsis_job SET error = 'again' WHERE id = ?", poison.id().value());
      Job next = job("next", 50);
      writer.insertAll(List.of(next));
      await(() -> seen.contains(next.id()), "the job inserted after the bad row");

      // and a reconnect re-reads the window that contains it
      PostgresFixture.terminateFeed(db, ids.get(reader));
      Job later = job("later", 50);
      writer.insertAll(List.of(later));
      await(() -> seen.contains(later.id()), "the job inserted during the outage");
      assertTrue(reader.isChangeFeedConnected());
      assertFalse(seen.contains(poison.id()));
    }
  }

  // ---- pooled connections ----------------------------------------------------------------------

  @Test
  void aFeedThatFailsIsEvictedFromThePoolInsteadOfReturnedWhileStillListening() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    TestPool pool = new TestPool(db, true);
    PostgresJobStore writer = open(db);
    AtomicBoolean failed = new AtomicBoolean();
    List<JobId> delivered = Collections.synchronizedList(new ArrayList<>());
    ChangeFeed feed =
        new ChangeFeed(
            pool,
            "metopsis-feed-evict",
            Duration.ofSeconds(5),
            Duration.ofSeconds(1),
            Duration.ofSeconds(30),
            new JobRows(PostgresFixture.codec()),
            j -> {},
            j -> {
              if (failed.compareAndSet(false, true)) {
                throw new IllegalStateException("consumer failure");
              }
              delivered.add(j.id());
            });
    open.add(feed);
    feed.start();
    assertTrue(feed.isConnected());

    Job job = job("trigger", 50);
    writer.insertAll(List.of(job));
    await(() -> delivered.contains(job.id()), "the row re-read after the failure");
    await(feed::isConnected, "the feed reconnecting");

    assertEquals(1, pool.aborted.get(), "the failed feed connection must be aborted, not pooled");
    assertEquals(2, pool.created.get(), "the reconnect needs a new physical connection");
    assertEquals(1, PostgresFixture.feedBackends(db, "evict"), "no listening leftover in the pool");
  }

  @Test
  void writesDoNotDependOnThePoolsAutoCommitDefault() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    TestPool manualCommit = new TestPool(db, false);
    PostgresJobStore store = open(manualCommit);
    PostgresJobStore plain = open(db);

    Job a = job("a", 50);
    store.insertAll(List.of(a));
    Job running = a.start("w", T0, T0.plus(LEASE));
    assertTrue(store.compareAndSet(a, running));
    Job done = running.succeed(T0.plusSeconds(1));
    assertTrue(store.compareAndSet(running, done));

    // visible to a plain connection: the update was committed, not rolled back when returned
    assertEquals(Optional.of(done), plain.find(a.id()));
    assertEquals(1, store.deleteFinishedBefore(T0.plus(Duration.ofHours(1)), 10));
    assertEquals(Optional.empty(), plain.find(a.id()));

    Job b = job("b", 50);
    plain.insertAll(List.of(b));
    assertEquals(b.id(), store.claim(claim()).orElseThrow().id());
    assertEquals(Optional.of(b.start("w", T0, T0.plus(LEASE)).id()), plain.find(b.id()).map(Job::id));
    assertEquals(com.metopsis.jobs.JobStatus.RUNNING, plain.find(b.id()).orElseThrow().status());

    PostgresJobLogStore logs = new PostgresJobLogStore(manualCommit);
    Job c = job("c", 50);
    plain.insertAll(List.of(c));
    logs.append(c.id(), List.of(new JobLogLine(1, T0, 1, LogLevel.INFO, "x", "hello")));
    assertEquals(1, new PostgresJobLogStore(db).read(c.id(), 0, 10).size());
    assertEquals(1, logs.read(c.id(), 0, 10).size());
  }

  // ---- a database that is down when the store starts --------------------------------------------

  @Test
  void changesMadeBeforeTheFeedFirstConnectsAreDeliveredNotJustRemembered() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    CountDownLatch databaseBack = new CountDownLatch(1);
    TestPool pool = new TestPool(db, true).downUntil(databaseBack);
    PostgresJobStore late = open(pool); // the feed's first attempt fails: start returns anyway
    assertFalse(late.isChangeFeedConnected());

    List<JobId> seen = Collections.synchronizedList(new ArrayList<>());
    try (AutoCloseable ignored = late.subscribe((before, after) -> seen.add(after.id()))) {
      Job early = job("early", 50);
      open(db).insertAll(List.of(early)); // written while this node's feed is still down
      databaseBack.countDown();
      await(() -> seen.contains(early.id()), "the job written before the first connection");
    }
  }

  // ---- purge versus a dependent being inserted --------------------------------------------------

  @Test
  void aJobALockedDependentUsesIsNotPurged() throws Exception {
    DataSource db = PostgresFixture.freshDatabase();
    PostgresJobStore store = open(db);
    Job dependency = job("dependency", 50);
    store.insertAll(List.of(dependency));
    Job running = store.claim(claim()).orElseThrow();
    Job done = running.succeed(T0.plusSeconds(1));
    assertTrue(store.compareAndSet(running, done));

    try (Connection inserting = db.getConnection()) {
      inserting.setAutoCommit(false);
      // what insertAll does first for a job that depends on `dependency`
      try (PreparedStatement ps = inserting.prepareStatement("SELECT id FROM metopsis_job WHERE id = ? FOR SHARE")) {
        ps.setObject(1, dependency.id().value());
        ps.execute();
      }
      assertEquals(0, store.deleteFinishedBefore(T0.plus(Duration.ofHours(1)), 10), "locked by an insert in progress");
      inserting.rollback();
    }
    assertEquals(1, store.deleteFinishedBefore(T0.plus(Duration.ofHours(1)), 10));
  }
}
