package com.metopsis.core;

import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.ExecutionResult;
import com.metopsis.core.internal.json.JsonException;
import com.metopsis.core.internal.probe.ProbeResultMapper;
import com.metopsis.core.internal.process.ProcessExecution;
import com.metopsis.core.probe.ProbeException;
import com.metopsis.core.probe.ProbeResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/** Reads container, stream and chapter information. Stateless and thread-safe. */
public final class FFprobe {

  public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

  private final FFmpegBinary binary;
  private final Duration timeout;

  private FFprobe(FFmpegBinary binary, Duration timeout) {
    this.binary = Objects.requireNonNull(binary, "binary");
    this.timeout = Objects.requireNonNull(timeout, "timeout");
  }

  public static FFprobe of(FFmpegBinary binary) {
    return new FFprobe(binary, DEFAULT_TIMEOUT);
  }

  /** Remote inputs can be slow to open; raise the timeout for those. */
  public FFprobe withTimeout(Duration value) {
    return new FFprobe(binary, value);
  }

  public ProbeResult probe(Path file) throws InterruptedException {
    return probe(file.toAbsolutePath().toString());
  }

  /**
   * Probes a file path or URL.
   *
   * @throws ProbeException if FFprobe fails, times out or produces unreadable output
   */
  public ProbeResult probe(String url) throws InterruptedException {
    List<String> commandLine =
        List.of(
            binary.ffprobe().toString(),
            "-hide_banner",
            "-loglevel",
            "level+error",
            "-print_format",
            "json",
            "-show_format",
            "-show_streams",
            "-show_chapters",
            url);
    ProcessExecution execution =
        ProcessExecution.start(
            commandLine,
            ExecutionOptions.defaults().withTimeout(timeout).withGracePeriod(Duration.ofSeconds(2)),
            ProcessExecution.StdoutMode.CAPTURE);
    try (execution) {
      ExecutionResult result = execution.await();
      return switch (result) {
        case ExecutionResult.Succeeded s -> parse(url, execution.capturedStdout());
        case ExecutionResult.Failed f ->
            throw new ProbeException("Cannot probe " + url + ": " + f.errorSummary());
        case ExecutionResult.TimedOut t ->
            throw new ProbeException("Probing " + url + " timed out after " + t.timeout());
        case ExecutionResult.Cancelled c -> throw new ProbeException("Probing " + url + " was cancelled");
      };
    }
  }

  private static ProbeResult parse(String url, String json) {
    try {
      return ProbeResultMapper.map(json);
    } catch (JsonException | IllegalArgumentException e) {
      throw new ProbeException("Unreadable ffprobe output for " + url, e);
    }
  }
}
