package com.metopsis.spring.boot;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.Version;
import com.metopsis.jobs.JobEngine;
import com.metopsis.jobs.PoolUsage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * UP when FFmpeg is at least {@link FFmpegBinary#MINIMUM_SUPPORTED} and the engine is running.
 * Details: the FFmpeg path and version, the worker id, pool usage and, with a shared store, the
 * change feed (DOWN when it has been disconnected longer than the lease duration).
 */
public final class MetopsisHealthIndicator implements HealthIndicator {

  private final FFmpegBinary binary;
  private final JobEngine engine;
  private final ChangeFeedStatus changeFeed;
  private final Clock clock;

  public MetopsisHealthIndicator(FFmpegBinary binary, JobEngine engine) {
    this(binary, engine, null);
  }

  /** @param changeFeed the shared store's change feed, or null for a store without one */
  public MetopsisHealthIndicator(FFmpegBinary binary, JobEngine engine, ChangeFeedStatus changeFeed) {
    this(binary, engine, changeFeed, Clock.systemUTC());
  }

  MetopsisHealthIndicator(FFmpegBinary binary, JobEngine engine, ChangeFeedStatus changeFeed, Clock clock) {
    this.binary = binary;
    this.engine = engine;
    this.changeFeed = changeFeed;
    this.clock = clock;
  }

  @Override
  public Health health() {
    Health.Builder health = Health.up();
    health.withDetail("ffmpeg", binary.ffmpeg().toString());
    try {
      Version version = binary.version(); // cached after the first call
      health.withDetail("version", version.toString());
      if (!version.isAtLeast(FFmpegBinary.MINIMUM_SUPPORTED)) {
        health.down().withDetail("reason", "FFmpeg " + FFmpegBinary.MINIMUM_SUPPORTED + " or newer is required");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Health.unknown().withDetail("reason", "interrupted").build();
    } catch (RuntimeException e) {
      health.down().withDetail("reason", "FFmpeg does not run: " + e.getMessage());
    }
    if (!engine.isRunning()) {
      health.down().withDetail("engine", "stopped");
    }
    health.withDetail("worker", engine.config().workerId());
    if (changeFeed != null) {
      checkChangeFeed(health);
    }
    Map<String, String> pools = new LinkedHashMap<>();
    for (PoolUsage pool : engine.pools()) {
      pools.put(pool.name(), pool.inUse() + "/" + pool.capacity());
    }
    health.withDetail("pools", pools);
    return health.build();
  }

  /**
   * Without its change feed a node does not see other workers' jobs (remote cancels, new work). A
   * short outage is normal (the feed reconnects); longer than a lease means this node is cut off
   * for as long as another node would take to presume it dead.
   */
  private void checkChangeFeed(Health.Builder health) {
    Optional<Instant> since = changeFeed.disconnectedSince();
    if (since.isEmpty()) {
      health.withDetail("changeFeed", "connected");
      return;
    }
    Duration down = Duration.between(since.get(), clock.instant());
    health.withDetail("changeFeed", "disconnected since " + since.get());
    if (down.compareTo(engine.config().leaseDuration()) > 0) {
      health.down().withDetail("reason", "the store's change feed has been down for " + down.toSeconds() + " s");
    }
  }
}
