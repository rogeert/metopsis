package com.metopsis.core.media.packaging;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs an {@link HlsPlan} step by step in the calling thread. The simple path for scripts, tests
 * and single-title tools; metopsis-jobs runs the same plan as a DAG with parallelism, retries and
 * persistence.
 */
public final class HlsPackager {

  private static final Logger LOG = LoggerFactory.getLogger(HlsPackager.class);

  private final FFmpeg ffmpeg;
  private final Duration stepTimeout;

  private HlsPackager(FFmpeg ffmpeg, Duration stepTimeout) {
    this.ffmpeg = Objects.requireNonNull(ffmpeg, "ffmpeg");
    this.stepTimeout = Objects.requireNonNull(stepTimeout, "stepTimeout");
  }

  /** Steps time out after 12 hours by default. */
  public static HlsPackager of(FFmpeg ffmpeg) {
    return new HlsPackager(ffmpeg, Duration.ofHours(12));
  }

  public HlsPackager withStepTimeout(Duration value) {
    return new HlsPackager(ffmpeg, value);
  }

  /**
   * Checks the FFmpeg build against the plan's requirements, then runs every step.
   *
   * @return the master playlist path
   * @throws com.metopsis.core.media.MediaPlanningException if FFmpeg lacks an encoder or filter
   * @throws PackagingException if a step fails; earlier outputs are left in place
   */
  public Path run(HlsPlan plan, PackagingListener listener) throws InterruptedException {
    plan.requirements().requireSatisfiedBy(ffmpeg.binary().capabilities());
    plan.warnings().forEach(w -> LOG.warn("{}: {}", plan.request().source().getFileName(), w));
    Set<String> done = new HashSet<>();
    for (PackagingStep step : plan.steps()) {
      if (!done.containsAll(step.dependsOn())) {
        throw new IllegalStateException("Step " + step.id() + " is ordered before its dependencies");
      }
      listener.stepStarted(step);
      LOG.info("{}: {}", step.id(), step.description());
      switch (step) {
        case PackagingStep.Encode encode -> encode(encode, listener);
        case PackagingStep.WriteFile write -> write(write);
        case PackagingStep.UpdateMaster update -> MasterPlaylistFiles.update(update.id(), update.path(), update.updates());
      }
      done.add(step.id());
      listener.stepFinished(step);
    }
    return plan.masterPlaylistPath();
  }

  public Path run(HlsPlan plan) throws InterruptedException {
    return run(plan, PackagingListener.NONE);
  }

  private void encode(PackagingStep.Encode step, PackagingListener listener) throws InterruptedException {
    for (Path dir : step.directories()) {
      try {
        Files.createDirectories(dir);
      } catch (IOException e) {
        throw new PackagingException(step.id(), "cannot create " + dir, e);
      }
    }
    ExecutionResult result =
        ffmpeg.run(
            step.command(),
            ExecutionOptions.defaults()
                .withTimeout(stepTimeout)
                .onProgress(progress -> listener.progress(step, progress)));
    if (!result.isSuccess()) {
      throw new PackagingException(step.id(), result);
    }
  }

  private static void write(PackagingStep.WriteFile step) {
    Path target = step.path();
    if (target.getFileName().toString().equals(HlsPlan.MASTER_PLAYLIST)) {
      // under the master lock: a track may be merged into this package at the same time
      MasterPlaylistFiles.replace(step.id(), target, step.content());
      return;
    }
    try {
      MasterPlaylistFiles.write(target, step.content());
    } catch (IOException e) {
      throw new PackagingException(step.id(), "cannot write " + target, e);
    }
  }
}
