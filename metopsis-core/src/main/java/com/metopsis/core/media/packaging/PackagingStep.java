package com.metopsis.core.media.packaging;

import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One unit of work in a plan. Steps name the steps they depend on, so a plan is a DAG: {@link
 * HlsPackager} runs it in order, the job engine runs independent steps in parallel.
 */
public sealed interface PackagingStep {

  /** Unique within the plan, e.g. {@code video-720p}. */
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

  /**
   * Add renditions to the {@code master.m3u8} of an existing package: read it, apply the updates,
   * write it back atomically, under a lock so steps of different jobs do not lose each other's
   * renditions. Fails when the master is missing or cannot be rewritten (see {@code
   * PlaylistParser}).
   */
  record UpdateMaster(String id, String description, Path path, List<MasterUpdate> updates, List<String> dependsOn)
      implements PackagingStep {
    public UpdateMaster {
      Objects.requireNonNull(id);
      Objects.requireNonNull(description);
      Objects.requireNonNull(path);
      updates = List.copyOf(updates);
      dependsOn = List.copyOf(dependsOn);
    }
  }

  /**
   * Write the package's {@code master.m3u8} from the plan, atomically and under the master's lock:
   * a track may be merged into the same package at that moment.
   */
  record WriteMaster(String id, String description, Path path, MasterPlaylist playlist, List<String> dependsOn)
      implements PackagingStep {
    public WriteMaster {
      Objects.requireNonNull(id);
      Objects.requireNonNull(description);
      Objects.requireNonNull(path);
      Objects.requireNonNull(playlist);
      dependsOn = List.copyOf(dependsOn);
    }
  }

  /**
   * Make the package's content key unless the key store has it. The plan carries only the key's id
   * and folder: the bytes are made when the step runs ({@link ContentKeys}).
   *
   * @param existing the key must already exist: a track added to an encrypted package
   */
  record WriteKey(String id, String description, HlsEncryption encryption, boolean existing, List<String> dependsOn)
      implements PackagingStep {
    public WriteKey {
      Objects.requireNonNull(id);
      Objects.requireNonNull(description);
      Objects.requireNonNull(encryption);
      dependsOn = List.copyOf(dependsOn);
    }
  }

  /**
   * Encrypt the renditions FFmpeg wrote in the clear and publish them with their playlists ({@link
   * SegmentEncryptor}). After every encode, before the master.
   *
   * @param directories the rendition folders (the clear copies are inside them)
   */
  record EncryptSegments(String id, String description, HlsEncryption encryption, List<Path> directories, List<String> dependsOn)
      implements PackagingStep {
    public EncryptSegments {
      Objects.requireNonNull(id);
      Objects.requireNonNull(description);
      Objects.requireNonNull(encryption);
      directories = List.copyOf(directories);
      dependsOn = List.copyOf(dependsOn);
    }
  }

  /** Write a small text file (a subtitle playlist) atomically. */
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
