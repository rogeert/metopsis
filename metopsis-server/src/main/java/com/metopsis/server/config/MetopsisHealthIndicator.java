package com.metopsis.server.config;

import com.metopsis.core.FFmpegBinary;
import com.metopsis.core.Version;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.PoolUsage;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * UP when FFmpeg is at least {@link FFmpegBinary#MINIMUM_SUPPORTED} and the engine is running.
 * Details: the FFmpeg path and version, and pool usage.
 */
public final class MetopsisHealthIndicator implements HealthIndicator {

  private final FFmpegBinary binary;
  private final JobEngine engine;

  public MetopsisHealthIndicator(FFmpegBinary binary, JobEngine engine) {
    this.binary = binary;
    this.engine = engine;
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
    Map<String, String> pools = new LinkedHashMap<>();
    for (PoolUsage pool : engine.pools()) {
      pools.put(pool.name(), pool.inUse() + "/" + pool.capacity());
    }
    health.withDetail("pools", pools);
    return health.build();
  }
}
