package com.metopsis.server.config;

import com.metopsis.engine.JobEngine;
import com.metopsis.engine.PoolUsage;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;

/**
 * Pool gauges and job event counters.
 *
 * <ul>
 *   <li>{@code metopsis.pool.capacity} and {@code metopsis.pool.in.use}, tagged {@code pool};
 *   <li>{@code metopsis.job.events}, tagged {@code type} ({@code job-succeeded}, {@code
 *       job-failed}, …). Progress events are not counted. Counts are what this node's engine saw,
 *       which with a shared store is every node's jobs.
 * </ul>
 */
public final class MetopsisMetrics implements MeterBinder {

  private final JobEngine engine;

  public MetopsisMetrics(JobEngine engine) {
    this.engine = engine;
  }

  @Override
  public void bindTo(MeterRegistry registry) {
    for (PoolUsage pool : engine.pools()) {
      String name = pool.name();
      Gauge.builder("metopsis.pool.capacity", engine, e -> usage(e, name).capacity())
          .tag("pool", name)
          .description("Permits of the pool on this worker")
          .register(registry);
      Gauge.builder("metopsis.pool.in.use", engine, e -> usage(e, name).inUse())
          .tag("pool", name)
          .description("Permits in use on this worker")
          .register(registry);
    }
    engine.addListener(event -> {
      if (!"job-progress".equals(event.type())) {
        Counter.builder("metopsis.job.events").tag("type", event.type()).register(registry).increment();
      }
    });
  }

  private static PoolUsage usage(JobEngine engine, String name) {
    return engine.pools().stream()
        .filter(p -> p.name().equals(name))
        .findFirst()
        .orElse(new PoolUsage(name, 0, 0));
  }
}
