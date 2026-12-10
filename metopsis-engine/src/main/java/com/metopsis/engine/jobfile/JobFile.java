package com.metopsis.engine.jobfile;

import com.metopsis.engine.RetryPolicy;
import com.metopsis.core.media.VideoCodec;
import com.metopsis.core.media.extract.StreamExtraction;
import com.metopsis.core.media.hardware.HardwareProfile;
import com.metopsis.core.media.ladder.Ladder;
import com.metopsis.core.media.packaging.AudioSettings;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.PackagingStrategy;
import com.metopsis.core.media.packaging.SegmentFormat;
import com.metopsis.core.media.packaging.TrackOptions;
import com.metopsis.core.media.packaging.TrackPicks;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * A parsed {@code metopsis/v1} job file: validated and with variables resolved, but not yet
 * compiled into jobs (that needs FFprobe; see {@link JobFileCompiler}).
 *
 * <pre>{@code
 * apiVersion: metopsis/v1
 * kind: JobBatch
 * group: movie-4335
 * vars: { in: /media/in, out: /media/out }
 * defaults: { priority: 50, retry: { attempts: 2, backoff: 30s } }
 * jobs:
 *   - id: movie
 *     task:
 *       type: hls
 *       input: ${in}/movie.mkv
 *       output: ${out}/movie
 *       hardware: nvenc
 *       codec: hevc
 *   - id: thumbs
 *     dependsOn: [movie]
 *     task: { type: thumbnails, input: ${in}/movie.mkv, output: ${out}/movie/thumbs, every: 10s }
 * }</pre>
 */
public record JobFile(Optional<String> group, Defaults defaults, List<JobDefinition> jobs) {

  public static final String API_VERSION = "metopsis/v1";
  public static final String KIND = "JobBatch";

  /**
   * The JSON Schema (draft 2020-12) of {@code metopsis/v1} job files, for editors: the server
   * serves it so the UI's YAML editor can complete and lint. Validation itself is {@link
   * JobFileParser}'s; the schema is a guide and may be looser.
   */
  public static String jsonSchema() {
    try (InputStream in = JobFile.class.getResourceAsStream("metopsis-v1.schema.json")) {
      if (in == null) {
        throw new IllegalStateException("metopsis-v1.schema.json missing from the jar");
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public JobFile {
    Objects.requireNonNull(group);
    Objects.requireNonNull(defaults);
    jobs = List.copyOf(jobs);
  }

  /**
   * Settings every job inherits unless it overrides them.
   *
   * @param startAt the batch's scheduled start
   * @param after jobs of earlier batches the batch waits for: its jobs without a {@code dependsOn}
   *     in the file wait for them, so the whole batch does
   */
  public record Defaults(
      int priority,
      Optional<String> pool,
      RetryPolicy retry,
      Optional<Duration> timeout,
      Map<String, String> labels,
      Optional<Instant> startAt,
      List<After> after) {
    public Defaults {
      Objects.requireNonNull(pool);
      Objects.requireNonNull(retry);
      Objects.requireNonNull(timeout);
      labels = Map.copyOf(labels);
      Objects.requireNonNull(startAt);
      after = List.copyOf(after);
    }
  }

  /**
   * A job of an earlier batch (already submitted) to wait for: {@code after: [{ group, job }]}, or
   * its id. Found when the file is compiled by a server or engine; see {@link JobRefResolver}.
   */
  public sealed interface After {

    /** As people write it, for messages. */
    String describe();

    /** A job by its id, as the API and the UI show it. */
    record ById(String id) implements After {
      public ById {
        Objects.requireNonNull(id);
      }

      @Override
      public String describe() {
        return id;
      }
    }

    /** A job of a batch by its id in the batch's file ({@code package}). */
    record ByKey(String group, String job) implements After {
      public ByKey {
        Objects.requireNonNull(group);
        Objects.requireNonNull(job);
      }

      @Override
      public String describe() {
        return group + " / " + job;
      }
    }
  }

  /**
   * One entry of {@code jobs:}; per-job settings are already merged with the defaults.
   *
   * @param startAt not started before this instant
   * @param after jobs of earlier batches this one waits for, besides its {@code dependsOn}
   */
  public record JobDefinition(
      String id,
      String name,
      List<String> dependsOn,
      int priority,
      Optional<String> pool,
      RetryPolicy retry,
      Optional<Duration> timeout,
      Map<String, String> labels,
      TaskDefinition task,
      Optional<Instant> startAt,
      List<After> after) {
    public JobDefinition {
      Objects.requireNonNull(startAt);
      after = List.copyOf(after);
      Objects.requireNonNull(id);
      Objects.requireNonNull(name);
      dependsOn = List.copyOf(dependsOn);
      Objects.requireNonNull(pool);
      Objects.requireNonNull(retry);
      Objects.requireNonNull(timeout);
      labels = Map.copyOf(labels);
      Objects.requireNonNull(task);
    }
  }

  /** The {@code task:} of a job. */
  public sealed interface TaskDefinition {

    String type();

    /**
     * A raw FFmpeg invocation.
     *
     * @param workingDirectory the job file's directory: relative paths in {@code args} resolve
     *     against it, like those in {@code createDirectories}
     */
    record Ffmpeg(
        List<String> arguments, List<Path> createDirectories, Optional<Duration> mediaDuration, Path workingDirectory)
        implements TaskDefinition {
      public Ffmpeg {
        arguments = List.copyOf(arguments);
        createDirectories = List.copyOf(createDirectories);
        Objects.requireNonNull(mediaDuration);
        Objects.requireNonNull(workingDirectory);
      }

      @Override
      public String type() {
        return "ffmpeg";
      }
    }

    /**
     * HLS/CMAF packaging; compiled into one job per plan step.
     *
     * @param contents what the package holds: video (the ladder), audio, subtitles. Without video it
     *     is an audio-only package
     * @param picks the tracks of each kind it takes, when the file names them ({@code tracks: [1, 3]})
     * @param encrypted AES-128 for the audio and video segments, the key in the compiler's key store
     */
    record Hls(
        Path input,
        Path output,
        Ladder ladder,
        VideoCodec codec,
        HardwareProfile hardware,
        PackagingStrategy strategy,
        Duration segmentDuration,
        SegmentFormat segmentFormat,
        AudioSettings audio,
        Set<HlsContent> contents,
        TrackPicks picks,
        boolean encrypted)
        implements TaskDefinition {
      public Hls {
        contents = Set.copyOf(contents);
        Objects.requireNonNull(picks);
        Objects.requireNonNull(input);
        Objects.requireNonNull(output);
        Objects.requireNonNull(ladder);
        Objects.requireNonNull(codec);
        Objects.requireNonNull(hardware);
        Objects.requireNonNull(strategy);
        Objects.requireNonNull(segmentDuration);
        Objects.requireNonNull(segmentFormat);
        Objects.requireNonNull(audio);
      }

      @Override
      public String type() {
        return "hls";
      }
    }

    /**
     * Audio ({@code hls-audio}) or subtitles ({@code hls-subtitles}) from {@code input} added to the
     * HLS package in {@code output}: encoded into its {@code audio/} or {@code sub/} folder, then
     * merged into its {@code master.m3u8}.
     *
     * @param replace whether a track may take the folder of one the package already has (re-encode
     *     it); otherwise that is a problem, found when the file is compiled
     */
    record HlsTracks(
        Path input,
        Path output,
        HlsContent content,
        AudioSettings audio,
        TrackOptions tracks,
        Duration segmentDuration,
        SegmentFormat segmentFormat,
        boolean replace)
        implements TaskDefinition {
      public HlsTracks {
        Objects.requireNonNull(input);
        Objects.requireNonNull(output);
        Objects.requireNonNull(content);
        Objects.requireNonNull(audio);
        Objects.requireNonNull(tracks);
        Objects.requireNonNull(segmentDuration);
        Objects.requireNonNull(segmentFormat);
        if (content == HlsContent.VIDEO) {
          throw new IllegalArgumentException("only audio or subtitles can be added to a package");
        }
      }

      @Override
      public String type() {
        return content == HlsContent.AUDIO ? "hls-audio" : "hls-subtitles";
      }
    }

    /**
     * One stream of {@code input} written to the file {@code output}, whose extension picks the
     * format (see {@code StreamExtraction}).
     *
     * @param stream the stream's absolute index, as {@code metopsis probe} lists it
     * @param bitrateKbps with {@code codec: aac} only
     */
    record Extract(Path input, Path output, int stream, StreamExtraction.Codec codec, OptionalInt bitrateKbps)
        implements TaskDefinition {
      public Extract {
        Objects.requireNonNull(input);
        Objects.requireNonNull(output);
        Objects.requireNonNull(codec);
        Objects.requireNonNull(bitrateKbps);
      }

      @Override
      public String type() {
        return "extract";
      }
    }

    /** One JPEG every {@code every}, scaled to {@code width}. */
    record Thumbnails(Path input, Path output, Duration every, int width) implements TaskDefinition {
      public Thumbnails {
        Objects.requireNonNull(input);
        Objects.requireNonNull(output);
        Objects.requireNonNull(every);
      }

      @Override
      public String type() {
        return "thumbnails";
      }
    }
  }
}
