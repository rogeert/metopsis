package com.metopsis.engine.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobCursor;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobQuery;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.JobStatus;
import com.metopsis.engine.store.ClaimRequest;
import com.metopsis.engine.store.JobStore;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * What every {@link JobStore} must do, written against the public SPI only. A persistent store
 * extends this and returns {@code n} store instances over one shared storage, each as a separate
 * worker would see it.
 */
public abstract class JobStoreContract {

  protected static final Instant T0 = Instant.parse("2026-12-01T10:00:00Z");
  private static final Duration LEASE = Duration.ofSeconds(10);

  /** {@code n} stores over the same data (the in-memory store returns one instance n times). */
  protected abstract List<JobStore> stores(int n);

  private JobStore store() {
    return stores(1).getFirst();
  }

  private static JobSpec spec(String name) {
    return JobSpec.of(name, new ContractPayloads.Noop(name));
  }

  private static Job job(String name, Instant now) {
    return Job.create(JobId.random(), Optional.empty(), spec(name), Set.of(), now);
  }

  private static ClaimRequest claimRequest(Instant now, Duration aging, String... pools) {
    return new ClaimRequest("worker", Set.of(pools), now, LEASE, aging);
  }

  private static ClaimRequest claimRequest(Instant now) {
    return claimRequest(now, Duration.ZERO, JobSpec.DEFAULT_POOL);
  }

  @Test
  void insertedJobsAreFound() {
    JobStore store = store();
    Job a = job("a", T0);
    store.insertAll(List.of(a));
    assertEquals(Optional.of(a), store.find(a.id()));
    assertEquals(Optional.empty(), store.find(JobId.random()));
  }

  @Test
  void insertAllRefusesDuplicatesAndInsertsNothing() {
    JobStore store = store();
    Job a = job("a", T0);
    Job b = job("b", T0);
    store.insertAll(List.of(a));
    assertThrows(RuntimeException.class, () -> store.insertAll(List.of(b, a)));
    assertEquals(Optional.empty(), store.find(b.id()));
  }

  @Test
  void compareAndSetRefusesAStaleVersion() {
    List<JobStore> stores = stores(2);
    Job a = job("a", T0);
    stores.get(0).insertAll(List.of(a));
    Job running = a.start("w1", T0, T0.plus(LEASE));
    assertTrue(stores.get(0).compareAndSet(a, running));
    assertFalse(stores.get(1).compareAndSet(a, a.cancel(T0, "late")));
    assertEquals(Optional.of(running), stores.get(1).find(a.id()));
  }

  @Test
  void claimPicksTheHighestPriority() {
    JobStore store = store();
    Job low = Job.create(JobId.random(), Optional.empty(), spec("low").withPriority(10), Set.of(), T0);
    Job high = Job.create(JobId.random(), Optional.empty(), spec("high").withPriority(90), Set.of(), T0);
    store.insertAll(List.of(low, high));
    Job claimed = store.claim(claimRequest(T0)).orElseThrow();
    assertEquals(high.id(), claimed.id());
    assertEquals(JobStatus.RUNNING, claimed.status());
    assertEquals(1, claimed.attempt());
    assertEquals(Optional.of("worker"), claimed.worker());
    assertEquals(Optional.of(T0.plus(LEASE)), claimed.leaseUntil());
    assertEquals(low.id(), store.claim(claimRequest(T0)).orElseThrow().id());
    assertEquals(Optional.empty(), store.claim(claimRequest(T0)));
  }

  @Test
  void equalPriorityClaimsTheLongestQueuedFirst() {
    JobStore store = store();
    Job later = job("later", T0.plusSeconds(5));
    Job earlier = job("earlier", T0);
    store.insertAll(List.of(later, earlier));
    assertEquals(earlier.id(), store.claim(claimRequest(T0.plusSeconds(10))).orElseThrow().id());
  }

  @Test
  void agingLetsALongWaitingJobOvertake() {
    Instant now = T0.plusSeconds(100);
    Job old = Job.create(JobId.random(), Optional.empty(), spec("old").withPriority(10), Set.of(), T0);
    Job fresh = Job.create(JobId.random(), Optional.empty(), spec("fresh").withPriority(12), Set.of(), now);

    JobStore withoutAging = store();
    withoutAging.insertAll(List.of(old, fresh));
    assertEquals(fresh.id(), withoutAging.claim(claimRequest(now)).orElseThrow().id());

    // 100 s waited at 10 s per point: 10 + 10 = 20 beats 12
    Job old2 = Job.create(JobId.random(), Optional.empty(), spec("old2").withPriority(10), Set.of(), T0);
    Job fresh2 = Job.create(JobId.random(), Optional.empty(), spec("fresh2").withPriority(12), Set.of(), now);
    JobStore withAging = store();
    withAging.insertAll(List.of(old2, fresh2));
    Job claimed = withAging.claim(claimRequest(now, Duration.ofSeconds(10), JobSpec.DEFAULT_POOL)).orElseThrow();
    assertEquals(old2.id(), claimed.id());
  }

  @Test
  void claimRespectsNotBefore() {
    JobStore store = store();
    Job scheduled = Job.create(JobId.random(), Optional.empty(), spec("later").withStartAt(T0.plusSeconds(60)), Set.of(), T0);
    store.insertAll(List.of(scheduled));
    assertEquals(Optional.empty(), store.claim(claimRequest(T0.plusSeconds(59))));
    assertEquals(scheduled.id(), store.claim(claimRequest(T0.plusSeconds(60))).orElseThrow().id());
  }

  @Test
  void claimOnlyTakesJobsFromTheRequestedPools() {
    JobStore store = store();
    Job gpu = Job.create(JobId.random(), Optional.empty(), spec("gpu").withPool("gpu"), Set.of(), T0);
    Job cpu = job("cpu", T0);
    store.insertAll(List.of(gpu, cpu));
    assertEquals(cpu.id(), store.claim(claimRequest(T0)).orElseThrow().id());
    assertEquals(Optional.empty(), store.claim(claimRequest(T0)));
    assertEquals(gpu.id(), store.claim(claimRequest(T0, Duration.ZERO, "gpu", "other")).orElseThrow().id());
  }

  @Test
  void claimNeverTakesWaitingOrRunningJobs() {
    JobStore store = store();
    Job a = job("a", T0);
    Job b = Job.create(JobId.random(), Optional.empty(), spec("b"), Set.of(a.id()), T0);
    store.insertAll(List.of(a, b));
    assertEquals(a.id(), store.claim(claimRequest(T0)).orElseThrow().id());
    assertEquals(Optional.empty(), store.claim(claimRequest(T0)));
  }

  @Test
  void concurrentClaimsAcrossStoresGetDistinctJobs() throws Exception {
    List<JobStore> stores = stores(2);
    List<Job> jobs = new ArrayList<>();
    for (int i = 0; i < 40; i++) {
      jobs.add(job("job-" + i, T0));
    }
    stores.getFirst().insertAll(jobs);

    List<JobId> claimed = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch go = new CountDownLatch(1);
    List<Thread> threads = new ArrayList<>();
    for (int t = 0; t < 8; t++) {
      JobStore mine = stores.get(t % stores.size());
      threads.add(Thread.ofVirtual().start(() -> {
        try {
          go.await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        }
        Optional<Job> next;
        while ((next = mine.claim(claimRequest(T0))).isPresent()) {
          claimed.add(next.get().id());
        }
      }));
    }
    go.countDown();
    for (Thread thread : threads) {
      thread.join();
    }
    assertEquals(40, claimed.size());
    assertEquals(40, new HashSet<>(claimed).size());
  }

  @Test
  void dependentsOfListsJobsThatDeclaredTheDependency() {
    JobStore store = store();
    Job a = job("a", T0);
    Job b = Job.create(JobId.random(), Optional.empty(), spec("b"), Set.of(a.id()), T0);
    Job c = Job.create(JobId.random(), Optional.empty(), spec("c"), Set.of(a.id(), b.id()), T0);
    Job unrelated = job("x", T0);
    store.insertAll(List.of(a, b, c, unrelated));
    assertEquals(Set.of(b.id(), c.id()), idsOf(store.dependentsOf(a.id())));
    assertEquals(Set.of(c.id()), idsOf(store.dependentsOf(b.id())));
    assertEquals(Set.of(), idsOf(store.dependentsOf(c.id())));
  }

  @Test
  void expiredLeasesAreRunningJobsPastTheirLease() {
    JobStore store = store();
    Job a = job("a", T0);
    Job b = job("b", T0.plusSeconds(1));
    store.insertAll(List.of(a, b));
    Job claimed = store.claim(claimRequest(T0)).orElseThrow();
    assertEquals(Set.of(), idsOf(store.expiredLeases(T0.plusSeconds(5))));
    assertEquals(Set.of(claimed.id()), idsOf(store.expiredLeases(T0.plusSeconds(11))));
  }

  @Test
  void queryFiltersByStatusGroupAndLabels() {
    JobStore store = store();
    Job plain = job("plain", T0);
    Job grouped =
        Job.create(JobId.random(), Optional.of("title-1"), spec("grouped").withLabel("user", "ann"), Set.of(), T0.plusSeconds(1));
    Job waiting = Job.create(JobId.random(), Optional.empty(), spec("waiting"), Set.of(plain.id()), T0.plusSeconds(2));
    store.insertAll(List.of(plain, grouped, waiting));

    assertEquals(Set.of(grouped.id()), idsOf(store.query(JobQuery.all().withGroup("title-1"))));
    assertEquals(Set.of(grouped.id()), idsOf(store.query(JobQuery.all().withLabel("user", "ann"))));
    assertEquals(Set.of(), idsOf(store.query(JobQuery.all().withLabel("user", "bob"))));
    assertEquals(Set.of(waiting.id()), idsOf(store.query(JobQuery.all().withStatuses(Set.of(JobStatus.WAITING)))));
    assertEquals(
        Set.of(plain.id(), grouped.id()), idsOf(store.query(JobQuery.all().withStatuses(Set.of(JobStatus.QUEUED)))));
    assertEquals(3, store.query(JobQuery.active()).size());
  }

  @Test
  void queryReturnsNewestFirstAndHonoursTheLimit() {
    JobStore store = store();
    Job a = job("a", T0);
    Job b = job("b", T0.plusSeconds(1));
    Job c = job("c", T0.plusSeconds(2));
    store.insertAll(List.of(a, c, b));
    assertEquals(List.of(c.id(), b.id(), a.id()), store.query(JobQuery.all()).stream().map(Job::id).toList());
    assertEquals(List.of(c.id(), b.id()), store.query(JobQuery.all().withLimit(2)).stream().map(Job::id).toList());
  }

  @Test
  void pagingWithABeforeCursorNeitherRepeatsNorSkipsJobs() {
    JobStore store = store();
    List<Job> jobs = new ArrayList<>();
    // two batches sharing a creation instant, plus singles, so pages end inside a batch
    for (int i = 0; i < 5; i++) {
      jobs.add(job("batch1-" + i, T0.plusSeconds(10)));
    }
    for (int i = 0; i < 4; i++) {
      jobs.add(job("batch2-" + i, T0.plusSeconds(20)));
    }
    jobs.add(job("single-1", T0));
    jobs.add(job("single-2", T0.plusSeconds(30)));
    store.insertAll(jobs);

    List<JobId> everything = store.query(JobQuery.all()).stream().map(Job::id).toList();
    assertEquals(11, everything.size());

    for (int pageSize : new int[] {1, 2, 3, 4}) {
      List<JobId> paged = new ArrayList<>();
      JobQuery query = JobQuery.all().withLimit(pageSize);
      List<Job> page = store.query(query);
      while (!page.isEmpty()) {
        page.forEach(j -> paged.add(j.id()));
        page = store.query(query.withBefore(JobCursor.of(page.getLast())));
      }
      assertEquals(everything, paged, "page size " + pageSize);
    }
  }

  @Test
  void beforeCombinesWithOtherFilters() {
    JobStore store = store();
    Job a = Job.create(JobId.random(), Optional.of("g"), spec("a"), Set.of(), T0);
    Job b = Job.create(JobId.random(), Optional.of("g"), spec("b"), Set.of(), T0.plusSeconds(1));
    Job other = Job.create(JobId.random(), Optional.of("h"), spec("other"), Set.of(), T0);
    store.insertAll(List.of(a, b, other));
    assertEquals(
        List.of(a.id()),
        store.query(JobQuery.all().withGroup("g").withBefore(JobCursor.of(b))).stream().map(Job::id).toList());
  }

  @Test
  void deleteFinishedBeforeRemovesOldFinishedJobsOnly() {
    JobStore store = store();
    Job oldDone = finished(store, "old", T0);
    Job recentDone = finished(store, "recent", T0.plus(Duration.ofHours(2)));
    Job queued = job("queued", T0);
    store.insertAll(List.of(queued));

    Instant cutoff = T0.plus(Duration.ofHours(1));
    assertEquals(1, store.deleteFinishedBefore(cutoff, 100));
    assertEquals(Optional.empty(), store.find(oldDone.id()));
    assertTrue(store.find(recentDone.id()).isPresent());
    assertTrue(store.find(queued.id()).isPresent());
    assertEquals(0, store.deleteFinishedBefore(cutoff, 100));
  }

  @Test
  void deleteFinishedBeforeHonoursTheLimitOldestFirst() {
    JobStore store = store();
    Job first = finished(store, "first", T0);
    Job second = finished(store, "second", T0.plusSeconds(1));
    Job third = finished(store, "third", T0.plusSeconds(2));
    Instant cutoff = T0.plus(Duration.ofHours(1));
    assertEquals(2, store.deleteFinishedBefore(cutoff, 2));
    assertEquals(Optional.empty(), store.find(first.id()));
    assertEquals(Optional.empty(), store.find(second.id()));
    assertTrue(store.find(third.id()).isPresent());
  }

  @Test
  void deleteFinishedBeforeKeepsJobsAnUnfinishedJobDependsOn() {
    JobStore store = store();
    Job dependency = job("dependency", T0);
    Job dependent = Job.create(JobId.random(), Optional.empty(), spec("dependent"), Set.of(dependency.id()), T0);
    store.insertAll(List.of(dependency, dependent));
    Job running = store.claim(claimRequest(T0)).orElseThrow();
    Job done = running.succeed(T0.plusSeconds(1));
    assertTrue(store.compareAndSet(running, done));

    Instant cutoff = T0.plus(Duration.ofHours(1));
    assertEquals(0, store.deleteFinishedBefore(cutoff, 100));
    assertTrue(store.find(dependency.id()).isPresent());
    assertEquals(Set.of(dependent.id()), idsOf(store.dependentsOf(dependency.id())));

    // once the dependent is finished too, both go
    Job cancelled = dependent.cancel(T0.plusSeconds(2), "not needed");
    assertTrue(store.compareAndSet(dependent, cancelled));
    assertEquals(2, store.deleteFinishedBefore(cutoff, 100));
    assertEquals(Optional.empty(), store.find(dependency.id()));
    assertEquals(Optional.empty(), store.find(dependent.id()));
    assertEquals(Set.of(), idsOf(store.dependentsOf(dependency.id())));
  }

  @Test
  void subscribersSeeEachJobsChangesInVersionOrder() throws Exception {
    List<JobStore> stores = stores(2);
    List<Long> versions = Collections.synchronizedList(new ArrayList<>());
    CountDownLatch last = new CountDownLatch(1);
    Job a = job("a", T0);
    AutoCloseable subscription =
        stores.get(1)
            .subscribe(
                (before, after) -> {
                  if (after.id().equals(a.id())) {
                    versions.add(after.version());
                    if (after.version() == 4) {
                      last.countDown();
                    }
                  }
                });
    try {
      JobStore writer = stores.get(0);
      writer.insertAll(List.of(a));
      Job current = a;
      Job running = current.start("w", T0, T0.plus(LEASE));
      assertTrue(writer.compareAndSet(current, running));
      current = running;
      for (int i = 1; i <= 2; i++) {
        Job renewed = current.renewLease(T0.plusSeconds(i), T0.plusSeconds(i).plus(LEASE));
        assertTrue(writer.compareAndSet(current, renewed));
        current = renewed;
      }
      Job done = current.succeed(T0.plusSeconds(3));
      assertTrue(writer.compareAndSet(current, done));
      assertTrue(last.await(10, TimeUnit.SECONDS), "version 4 was not delivered");
    } finally {
      subscription.close();
    }
    // a shared store may coalesce versions, but never reorders them
    for (int i = 1; i < versions.size(); i++) {
      assertTrue(versions.get(i) > versions.get(i - 1), "versions out of order: " + versions);
    }
    assertEquals(4L, versions.getLast());
  }

  /** Inserts a job and drives it to SUCCEEDED, finishing at {@code finishedAt}. */
  private Job finished(JobStore store, String name, Instant finishedAt) {
    Job created = job(name, finishedAt.minusSeconds(10));
    store.insertAll(List.of(created));
    Job running = created.start("w", finishedAt.minusSeconds(5), finishedAt.plus(LEASE));
    assertTrue(store.compareAndSet(created, running));
    Job done = running.succeed(finishedAt);
    assertTrue(store.compareAndSet(running, done));
    return done;
  }

  private static Set<JobId> idsOf(List<Job> jobs) {
    return new HashSet<>(jobs.stream().map(Job::id).toList());
  }
}
