package com.metopsis.core;

import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.internal.process.ProcessExecution;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The {@code ffmpeg} and {@code ffprobe} executables of one installation, with their version and
 * capabilities probed lazily and cached.
 *
 * <p>Resolution order of {@link #locate()}:
 *
 * <ol>
 *   <li>system property {@code metopsis.ffmpeg.home}
 *   <li>environment variable {@code METOPSIS_FFMPEG_HOME}
 *   <li>the {@code PATH}
 * </ol>
 *
 * A home may be either the directory holding the executables or its parent with a {@code bin}
 * directory.
 */
public final class FFmpegBinary {

  /** The FFmpeg release Metopsis is built and tested against. */
  public static final Version MINIMUM_SUPPORTED = Version.of(8, 0);

  public static final String HOME_PROPERTY = "metopsis.ffmpeg.home";
  public static final String HOME_ENVIRONMENT = "METOPSIS_FFMPEG_HOME";

  private static final Logger LOG = LoggerFactory.getLogger(FFmpegBinary.class);
  private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(30);
  private static final boolean WINDOWS =
      System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

  private final Path ffmpeg;
  private final Path ffprobe;
  private volatile Version version;
  private volatile Capabilities capabilities;

  private FFmpegBinary(Path ffmpeg, Path ffprobe) {
    this.ffmpeg = Objects.requireNonNull(ffmpeg, "ffmpeg");
    this.ffprobe = Objects.requireNonNull(ffprobe, "ffprobe");
  }

  public static FFmpegBinary of(Path ffmpeg, Path ffprobe) {
    return new FFmpegBinary(ffmpeg, ffprobe);
  }

  /** Both executables from {@code home} (or {@code home/bin}). */
  public static FFmpegBinary inDirectory(Path home) {
    return findIn(home)
        .orElseThrow(
            () -> new MetopsisException("No ffmpeg and ffprobe executables in " + home.toAbsolutePath()));
  }

  /** Locates an installation; see the class documentation for the resolution order. */
  public static FFmpegBinary locate() {
    List<String> searched = new ArrayList<>();
    for (String home :
        Stream.of(System.getProperty(HOME_PROPERTY), System.getenv(HOME_ENVIRONMENT))
            .filter(Objects::nonNull)
            .filter(s -> !s.isBlank())
            .toList()) {
      searched.add(home);
      Optional<FFmpegBinary> found = findIn(Path.of(home));
      if (found.isPresent()) {
        return found.get();
      }
      LOG.warn("Configured FFmpeg home {} holds no ffmpeg/ffprobe; continuing search", home);
    }
    String path = Objects.requireNonNullElse(System.getenv("PATH"), "");
    for (String dir : path.split(File.pathSeparator)) {
      if (dir.isBlank()) {
        continue;
      }
      searched.add(dir);
      Optional<FFmpegBinary> found = findIn(Path.of(dir));
      if (found.isPresent()) {
        return found.get();
      }
    }
    throw new MetopsisException(
        "FFmpeg not found. Set -D" + HOME_PROPERTY + " or " + HOME_ENVIRONMENT
            + ", or put ffmpeg and ffprobe on the PATH. Searched: " + searched);
  }

  private static Optional<FFmpegBinary> findIn(Path home) {
    for (Path dir : List.of(home, home.resolve("bin"))) {
      Path ffmpeg = dir.resolve(executable("ffmpeg"));
      Path ffprobe = dir.resolve(executable("ffprobe"));
      if (Files.isExecutable(ffmpeg) && Files.isExecutable(ffprobe)) {
        return Optional.of(new FFmpegBinary(ffmpeg, ffprobe));
      }
    }
    return Optional.empty();
  }

  private static String executable(String name) {
    return WINDOWS ? name + ".exe" : name;
  }

  public Path ffmpeg() {
    return ffmpeg;
  }

  public Path ffprobe() {
    return ffprobe;
  }

  /** {@code ffmpeg -version}, cached after the first call. */
  public Version version() throws InterruptedException {
    Version v = version;
    if (v == null) {
      v = Version.parseBanner(capture(List.of("-version")));
      version = v;
      LOG.debug("FFmpeg {} at {}", v, ffmpeg);
    }
    return v;
  }

  /** Throws unless this installation is at least {@code minimum}. */
  public FFmpegBinary requireVersion(Version minimum) throws InterruptedException {
    Version v = version();
    if (!v.isAtLeast(minimum)) {
      throw new MetopsisException(
          "FFmpeg " + minimum + " or newer is required, found " + v + " at " + ffmpeg);
    }
    return this;
  }

  /** Hardware accelerations, encoders, decoders and filters; cached after the first call. */
  public Capabilities capabilities() throws InterruptedException {
    Capabilities c = capabilities;
    if (c == null) {
      c =
          new Capabilities(
              Capabilities.parseHardwareAccelerations(capture(List.of("-hwaccels"))),
              Capabilities.parseCodecs(capture(List.of("-encoders"))),
              Capabilities.parseCodecs(capture(List.of("-decoders"))),
              Capabilities.parseFilters(capture(List.of("-filters"))));
      capabilities = c;
    }
    return c;
  }

  private String capture(List<String> arguments) throws InterruptedException {
    List<String> line = new ArrayList<>();
    line.add(ffmpeg.toString());
    line.add("-hide_banner");
    line.addAll(arguments);
    ProcessExecution execution =
        ProcessExecution.start(
            line,
            ExecutionOptions.defaults().withTimeout(PROBE_TIMEOUT).withGracePeriod(Duration.ofSeconds(2)),
            ProcessExecution.StdoutMode.CAPTURE);
    try (execution) {
      execution.await().orThrow();
      return execution.capturedStdout();
    }
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof FFmpegBinary other && ffmpeg.equals(other.ffmpeg) && ffprobe.equals(other.ffprobe);
  }

  @Override
  public int hashCode() {
    return Objects.hash(ffmpeg, ffprobe);
  }

  @Override
  public String toString() {
    return "FFmpegBinary[" + ffmpeg + ", " + ffprobe + "]";
  }
}
