package com.metopsis.engine.jobfile;

import com.metopsis.core.Capabilities;
import com.metopsis.core.MetopsisException;
import com.metopsis.core.command.FFmpegCommand;
import com.metopsis.core.command.Input;
import com.metopsis.core.command.Output;
import com.metopsis.core.command.StreamSpecifier;
import com.metopsis.core.filter.FilterChain;
import com.metopsis.core.filter.Filters;
import com.metopsis.core.media.extract.StreamExtraction;
import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.PlaylistParser;
import com.metopsis.core.hls.SessionKey;
import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.HlsEncryption;
import com.metopsis.core.media.packaging.HlsPlan;
import com.metopsis.core.media.packaging.HlsPlanner;
import com.metopsis.core.media.packaging.HlsRequest;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.task.FFmpegTask;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Compiles the task of one type (strategy): an HLS task into a plan, expanded later into one job
 * per step; any other into a single FFmpeg task.
 *
 * @param <T> the task type
 */
sealed interface TaskCompiler<T extends TaskDefinition>
    permits TaskCompiler.HlsCompiler, TaskCompiler.HlsTracksCompiler, TaskCompiler.FfmpegCompiler,
        TaskCompiler.ExtractCompiler, TaskCompiler.ThumbnailsCompiler {

  /**
   * @throws com.metopsis.core.media.MediaPlanningException when the task cannot be planned
   * @throws MetopsisException when its input cannot be probed
   */
  Compiled compile(T task) throws InterruptedException;

  /** What a task compiles to. */
  sealed interface Compiled {
    /** An HLS plan: one job per step. */
    record Planned(HlsPlan plan) implements Compiled {}

    /** One FFmpeg run. */
    record Single(FFmpegTask task) implements Compiled {}
  }

  /** Reads a source's streams; FFprobe in production. */
  @FunctionalInterface
  interface Prober {
    ProbeResult probe(Path file) throws InterruptedException;
  }

  /**
   * What the compilers share: how to probe, the FFmpeg build to check plans against, and the keys
   * of encrypted packages.
   *
   * @param keyStore where content keys go; encryption is refused without one
   * @param packageKeys the key of each encrypted package an {@code hls} job of the file makes, by
   *     output folder, so a track added to it in the same file encrypts with that key
   */
  record Context(Prober prober, Optional<Capabilities> capabilities, Optional<Path> keyStore, Map<Path, HlsEncryption> packageKeys) {
    public Context {
      Objects.requireNonNull(prober);
      Objects.requireNonNull(capabilities);
      Objects.requireNonNull(keyStore);
      packageKeys = Map.copyOf(packageKeys);
    }

    Path requireKeyStore() {
      return keyStore.orElseThrow(
          () -> new MediaPlanningException(
              "encryption needs a key store, outside the served folder: metopsis.server.playback.key-store on the server,"
                  + " --key-store with the CLI"));
    }

    /**
     * The key of the package in {@code output}: the one its {@code hls} job in this file makes, else
     * the one its master on disk names ({@code EXT-X-SESSION-KEY}); none for a clear package.
     */
    Optional<HlsEncryption> packageKey(Path output) {
      Path dir = output.toAbsolutePath().normalize();
      HlsEncryption planned = packageKeys.get(dir);
      if (planned != null) {
        return Optional.of(planned);
      }
      Path master = dir.resolve(HlsPlan.MASTER_PLAYLIST);
      if (!Files.isRegularFile(master)) {
        return Optional.empty();
      }
      MasterPlaylist onDisk;
      try {
        onDisk = PlaylistParser.parseMaster(Files.readString(master));
      } catch (IOException | IllegalArgumentException e) {
        // the track check reports an unreadable master
        return Optional.empty();
      }
      for (SessionKey key : onDisk.sessionKeys()) {
        Optional<UUID> kid = HlsEncryption.kidOf(key.uri());
        if (kid.isPresent()) {
          return Optional.of(new HlsEncryption(kid.get(), requireKeyStore()));
        }
        throw new MediaPlanningException("the package at " + dir + " is encrypted with a key Metopsis does not manage (" + key.uri() + ")");
      }
      return Optional.empty();
    }

    HlsPlan plan(Path input, HlsRequest request) throws InterruptedException {
      if (!Files.exists(input)) {
        throw new MetopsisException("input " + input + " does not exist (hls inputs are probed when the file is compiled)");
      }
      HlsPlan plan = HlsPlanner.plan(prober.probe(input), request);
      capabilities.ifPresent(c -> plan.requirements().requireSatisfiedBy(c));
      return plan;
    }
  }

  /** {@code hls}: a new package. */
  record HlsCompiler(Context context) implements TaskCompiler<TaskDefinition.Hls> {
    @Override
    public Compiled compile(TaskDefinition.Hls hls) throws InterruptedException {
      HlsRequest request =
          HlsRequest.of(hls.input(), hls.output()).toBuilder()
              .ladder(hls.ladder())
              .codec(hls.codec())
              .hardware(hls.hardware())
              .strategy(hls.strategy())
              .segmentDuration(hls.segmentDuration())
              .segmentFormat(hls.segmentFormat())
              .audio(hls.audio())
              .contents(hls.contents())
              .picks(hls.picks())
              .encryption(hls.encrypted() ? Optional.of(context.packageKeys().get(hls.output().toAbsolutePath().normalize())) : Optional.empty())
              .build();
      return new Compiled.Planned(context.plan(hls.input(), request));
    }
  }

  /** {@code hls-audio}, {@code hls-subtitles}: the package need not exist yet, its master is merged into when the job runs. */
  record HlsTracksCompiler(Context context) implements TaskCompiler<TaskDefinition.HlsTracks> {
    @Override
    public Compiled compile(TaskDefinition.HlsTracks tracks) throws InterruptedException {
      HlsRequest request =
          HlsRequest.addTracks(tracks.input(), tracks.output(), tracks.content()).toBuilder()
              .segmentDuration(tracks.segmentDuration())
              .segmentFormat(tracks.segmentFormat())
              .audio(tracks.audio())
              .tracks(tracks.tracks())
              // audio joins the package's encryption; subtitles stay clear
              .encryption(tracks.content() == HlsContent.AUDIO ? context.packageKey(tracks.output()) : Optional.empty())
              .build();
      return new Compiled.Planned(context.plan(tracks.input(), request));
    }
  }

  /** {@code ffmpeg}: the arguments as written, run in the job file's directory. */
  record FfmpegCompiler() implements TaskCompiler<TaskDefinition.Ffmpeg> {
    @Override
    public Compiled compile(TaskDefinition.Ffmpeg ff) {
      return new Compiled.Single(
          new FFmpegTask(ff.arguments(), ff.createDirectories(), ff.mediaDuration(), Optional.of(ff.workingDirectory())));
    }
  }

  /** {@code extract}: several extracts of one source probe it once, so one instance per compilation. */
  record ExtractCompiler(Context context, Map<Path, ProbeResult> probes) implements TaskCompiler<TaskDefinition.Extract> {
    ExtractCompiler(Context context) {
      this(context, new HashMap<>());
    }

    @Override
    public Compiled compile(TaskDefinition.Extract ex) throws InterruptedException {
      if (!Files.exists(ex.input())) {
        throw new MetopsisException("input " + ex.input() + " does not exist (extract inputs are probed when the file is compiled)");
      }
      ProbeResult source = probes.get(ex.input());
      if (source == null) {
        source = context.prober().probe(ex.input());
        probes.put(ex.input(), source);
      }
      StreamExtraction.Plan plan =
          StreamExtraction.plan(source, new StreamExtraction.Request(ex.input(), ex.stream(), ex.output(), ex.codec(), ex.bitrateKbps()));
      context.capabilities().ifPresent(c -> plan.requirements().requireSatisfiedBy(c));
      Path folder = ex.output().toAbsolutePath().getParent();
      return new Compiled.Single(new FFmpegTask(plan.command().toArguments(), folder == null ? List.of() : List.of(folder), source.duration()));
    }
  }

  /** {@code thumbnails}: the input is probed for progress only, so it may not exist yet. */
  record ThumbnailsCompiler(Context context) implements TaskCompiler<TaskDefinition.Thumbnails> {
    @Override
    public Compiled compile(TaskDefinition.Thumbnails th) throws InterruptedException {
      Optional<Duration> duration = Files.exists(th.input()) ? context.prober().probe(th.input()).duration() : Optional.empty();
      String rate = "1/" + BigDecimal.valueOf(th.every().toMillis()).movePointLeft(3).stripTrailingZeros().toPlainString();
      FFmpegCommand command =
          FFmpegCommand.create()
              .global(g -> g.withOverwrite(true))
              .input(Input.of(th.input()))
              .output(
                  Output.to(th.output().resolve("thumb_%05d.jpg"))
                      .map(StreamSpecifier.video(0).fromInput(0))
                      .videoFilter(FilterChain.of(Filters.fps(rate)).then(Filters.scale(Integer.toString(th.width()), "-2")))
                      .option("-q:v", "3"));
      return new Compiled.Single(new FFmpegTask(command.toArguments(), List.of(th.output()), duration));
    }
  }
}
