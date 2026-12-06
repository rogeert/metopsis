package com.metopsis.media.packaging;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
   * @throws com.metopsis.media.MediaPlanningException if FFmpeg lacks an encoder or filter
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

  /** Write to a temporary sibling, then rename: readers never see a half-written playlist. */
  private static void write(PackagingStep.WriteFile step) {
    Path target = step.path();
    try {
      Files.createDirectories(target.getParent());
      Path temp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
      Files.writeString(temp, step.content(), StandardCharsets.UTF_8);
      try {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (IOException e) {
      throw new PackagingException(step.id(), "cannot write " + target, e);
    }
  }
}
