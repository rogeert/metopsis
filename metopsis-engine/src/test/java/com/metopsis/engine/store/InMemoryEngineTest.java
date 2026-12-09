package com.metopsis.engine.store;

import com.metopsis.engine.JobId;
import com.metopsis.engine.JobLogLine;
import com.metopsis.engine.contract.EngineOnStoreContract;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

class InMemoryEngineTest extends EngineOnStoreContract {

  @Override
  protected List<JobStore> stores(int n) {
    return Collections.nCopies(n, new InMemoryJobStore());
  }

  private final JobLogStore logStore = new JobLogStore() {
    private final Map<JobId, Map<Long, JobLogLine>> lines = new ConcurrentHashMap<>();

    @Override
    public void append(JobId job, List<JobLogLine> batch) {
      // like ON CONFLICT DO NOTHING: the first line with a sequence wins
      batch.forEach(l -> lines.computeIfAbsent(job, k -> new ConcurrentHashMap<>()).putIfAbsent(l.sequence(), l));
    }

    @Override
    public List<JobLogLine> read(JobId job, long after, int limit) {
      return lines.getOrDefault(job, Map.of()).values().stream()
          .filter(l -> l.sequence() > after)
          .sorted(Comparator.comparingLong(JobLogLine::sequence))
          .limit(limit)
          .toList();
    }
  };

  @Override
  protected Optional<JobLogStore> logStore() {
    return Optional.of(logStore);
  }
}
