package com.metopsis.jobs.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.metopsis.jobs.Job;
import com.metopsis.jobs.JobId;
import com.metopsis.jobs.JobProgress;
import com.metopsis.jobs.JobSpec;
import com.metopsis.jobs.RetryPolicy;
import com.metopsis.jobs.contract.ContractPayloads;
import com.metopsis.jobs.contract.JobStoreContract;
import com.metopsis.jobs.store.ClaimRequest;
import com.metopsis.jobs.store.JobStore;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
class PostgresJobStoreTest extends JobStoreContract {

  private static final AtomicInteger WORKERS = new AtomicInteger();
  private final List<PostgresJobStore> open = new ArrayList<>();

  @Override
  protected List<JobStore> stores(int n) {
    DataSource dataSource = PostgresFixture.freshDatabase();
    List<JobStore> stores = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      stores.add(open(dataSource));
    }
    return stores;
  }

  private PostgresJobStore open(DataSource dataSource) {
    try {
      PostgresJobStore store =
          PostgresJobStore.start(
              dataSource, PostgresFixture.codec(), PostgresStoreOptions.defaults("test-" + WORKERS.incrementAndGet()));
      open.add(store);
      return store;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  @AfterEach
  void closeStores() {
    open.forEach(PostgresJobStore::close);
    open.clear();
  }

  @Test
  void everyFieldOfAJobSurvivesTheDatabase() {
    JobStore store = stores(1).getFirst();
    JobSpec spec =
        JobSpec.of("full", new ContractPayloads.Noop("full"))
            .withPriority(77)
            .withPool("gpu")
            .withRetry(RetryPolicy.attempts(3).withBackoff(Duration.ofSeconds(2), Duration.ofMinutes(1)))
            .withTimeout(Duration.ofMinutes(5))
            .withLabel("user", "ann \"the\" admin")
            .withLabel("title", "t-1")
            .withStartAt(T0.plusSeconds(60));
    Job dependency = Job.create(JobId.random(), Optional.empty(), JobSpec.of("dep", new ContractPayloads.Noop("dep")), Set.of(), T0);
    Job created = Job.create(JobId.random(), Optional.of("group-1"), spec, Set.of(dependency.id()), T0);
    store.insertAll(List.of(dependency, created));
    assertEquals(Optional.of(created), store.find(created.id()));

    Job queued = created.queue(T0.plusSeconds(1));
    assertTrue(store.compareAndSet(created, queued));
    assertEquals(Optional.of(queued), store.find(created.id()));

    Job claimed = store.claim(new ClaimRequest("w", Set.of("gpu"), T0.plusSeconds(60), Duration.ofSeconds(10), Duration.ZERO)).orElseThrow();
    assertEquals(queued.id(), claimed.id());
    Job progressed = claimed.withProgress(T0.plusSeconds(61), JobProgress.of(42.5, "2.4x, 96 fps"));
    assertTrue(store.compareAndSet(claimed, progressed));
    assertEquals(Optional.of(progressed), store.find(created.id()));

    Job retried = progressed.retry(T0.plusSeconds(62), "boom: line 1\nline 2", T0.plusSeconds(92));
    assertTrue(store.compareAndSet(progressed, retried));
    assertEquals(Optional.of(retried), store.find(created.id()));

    Job indeterminate = store.claim(new ClaimRequest("w", Set.of("gpu"), T0.plusSeconds(100), Duration.ofSeconds(10), Duration.ZERO)).orElseThrow();
    Job withDetailOnly = indeterminate.withProgress(T0.plusSeconds(101), JobProgress.indeterminate("probing"));
    assertTrue(store.compareAndSet(indeterminate, withDetailOnly));
    assertEquals(Optional.of(withDetailOnly), store.find(created.id()));
  }

  @Test
  void claimOrderEqualsEffectivePriorityUnderAFixedClock() {
    JobStore store = stores(1).getFirst();
    Instant now = T0.plusSeconds(300);
    Duration aging = Duration.ofSeconds(7);
    List<Job> jobs = new ArrayList<>();
    for (int i = 0; i < 24; i++) {
      JobSpec spec = JobSpec.of("job-" + i, new ContractPayloads.Noop("job-" + i)).withPriority((i * 37) % 100);
      jobs.add(Job.create(JobId.random(), Optional.empty(), spec, Set.of(), T0.plusSeconds((i * 13) % 50)));
    }
    store.insertAll(jobs);

    List<JobId> expected =
        jobs.stream()
            .sorted(
                Comparator.comparingLong((Job j) -> j.effectivePriority(now, aging))
                    .reversed()
                    .thenComparing(j -> j.queuedAt().orElseThrow())
                    .thenComparing(Job::id))
            .map(Job::id)
            .toList();

    List<JobId> claimed = new ArrayList<>();
    Optional<Job> next;
    while ((next = store.claim(new ClaimRequest("w", Set.of(JobSpec.DEFAULT_POOL), now, Duration.ofSeconds(10), aging))).isPresent()) {
      claimed.add(next.get().id());
    }
    assertEquals(expected, claimed);
  }
}
