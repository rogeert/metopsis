package com.metopsis.engine.store;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.metopsis.engine.Job;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobSpec;
import com.metopsis.engine.contract.ContractPayloads;
import com.metopsis.engine.contract.JobStoreContract;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class InMemoryJobStoreTest extends JobStoreContract {

  @Override
  protected List<JobStore> stores(int n) {
    JobStore shared = new InMemoryJobStore();
    return Collections.nCopies(n, shared);
  }

  @Test
  void deletedJobsLeaveNoDependentsIndexBehind() {
    InMemoryJobStore store = new InMemoryJobStore();
    Job a = Job.create(JobId.random(), Optional.empty(), JobSpec.of("a", new ContractPayloads.Noop("a")), Set.of(), T0);
    Job b = Job.create(JobId.random(), Optional.empty(), JobSpec.of("b", new ContractPayloads.Noop("b")), Set.of(a.id()), T0);
    store.insertAll(List.of(a, b));
    Job cancelledA = a.cancel(T0.plusSeconds(1), "x");
    Job cancelledB = b.cancel(T0.plusSeconds(1), "x");
    store.compareAndSet(a, cancelledA);
    store.compareAndSet(b, cancelledB);

    assertEquals(2, store.deleteFinishedBefore(T0.plus(Duration.ofHours(1)), 10));
    assertEquals(0, store.size());
    assertEquals(List.of(), store.dependentsOf(a.id()));
  }

  @Test
  void jobIdOrdersLikePostgresUuidsDo() {
    // a signed comparison would put the all-ones uuid first; PostgreSQL sorts it last
    JobId high = new JobId(new UUID(-1L, -1L));
    JobId low = new JobId(new UUID(1L, 1L));
    assertEquals(1, Integer.signum(high.compareTo(low)));
    assertEquals(-1, Integer.signum(low.compareTo(high)));
    assertEquals(0, high.compareTo(new JobId(new UUID(-1L, -1L))));
  }
}
