package com.metopsis.media.packaging;

import com.metopsis.core.command.FFmpegCommand;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One unit of work in a plan. Steps name the steps they depend on, so a plan is a DAG: {@link
 * HlsPackager} runs it in order, metopsis-jobs runs independent steps in parallel.
 */
public sealed interface PackagingStep {

  /** Unique within the plan, e.g. {@code video-v_720p}. */
  String id();

  String description();

  List<String> dependsOn();

  /**
   * Run FFmpeg.
   *
   * @param kind what the step encodes; schedulers use it to pick a resource pool
   * @param directories created before the command runs
   * @param mediaDuration duration of the media this step writes, for progress percentages
   */
  record Encode(
      String id,
      String description,
      Kind kind,
      FFmpegCommand command,
      List<Path> directories,
      Optional<Duration> mediaDuration,
      List<String> dependsOn)
      implements PackagingStep {
    public Encode {
      Objects.requireNonNull(id);
      Objects.requireNonNull(description);
      Objects.requireNonNull(kind);
      Objects.requireNonNull(command);
      directories = List.copyOf(directories);
      Objects.requireNonNull(mediaDuration);
      dependsOn = List.copyOf(dependsOn);
    }
  }

  /** The workload of an {@link Encode} step. */
  enum Kind {
    /** Video (possibly with audio muxed into the same run): heavy, uses the hardware profile. */
    VIDEO,
    AUDIO,
    SUBTITLES
  }

  /** Write a small text file (playlists) atomically. */
  record WriteFile(String id, String description, Path path, String content, List<String> dependsOn)
      implements PackagingStep {
    public WriteFile {
      Objects.requireNonNull(id);
      Objects.requireNonNull(description);
      Objects.requireNonNull(path);
      Objects.requireNonNull(content);
      dependsOn = List.copyOf(dependsOn);
    }
  }
}
