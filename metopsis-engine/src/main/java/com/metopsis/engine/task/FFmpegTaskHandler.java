package com.metopsis.engine.task;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.command.LogLevel;
import com.metopsis.core.execution.ExecutionOptions;
import com.metopsis.core.execution.Progress;
import com.metopsis.engine.JobProgress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalDouble;

/**
 * Runs {@link FFmpegTask}s. An interrupt (cancel, timeout, shutdown) stops FFmpeg gracefully
 * before the handler returns; a non-zero exit becomes the attempt's error message.
 */
public final class FFmpegTaskHandler implements TaskHandler<FFmpegTask> {

  /** The command line: part of the job, not of FFmpeg's own output. */
  static final String COMMAND_LOGGER = "com.metopsis.engine.task.ffmpeg";

  /** FFmpeg's stderr. */
  static final String FFMPEG_LOGGER = "com.metopsis.ffmpeg";

  private final FFmpeg ffmpeg;

  public FFmpegTaskHandler(FFmpeg ffmpeg) {
    this.ffmpeg = Objects.requireNonNull(ffmpeg);
  }

  @Override
  public Class<FFmpegTask> payloadType() {
    return FFmpegTask.class;
  }

  @Override
  public void execute(FFmpegTask task, TaskContext context) throws Exception {
    for (Path dir : task.directories()) {
      Files.createDirectories(dir);
    }
    Duration total = task.mediaDuration().orElse(null);
    context.log(COMMAND_LOGGER, LogLevel.INFO, "ffmpeg " + String.join(" ", task.arguments()));
    ExecutionOptions options =
        ExecutionOptions.defaults()
            .onProgress(p -> context.reportProgress(toJobProgress(p, total)))
            .onLog(line -> context.log(FFMPEG_LOGGER, line.level(), line.message()));
    if (task.workingDirectory().isPresent()) {
      options = options.withWorkingDirectory(task.workingDirectory().get());
    }
    ffmpeg.runArguments(task.arguments(), options).orThrow();
  }

  static JobProgress toJobProgress(Progress p, Duration total) {
    StringBuilder detail = new StringBuilder();
    p.speed().ifPresent(s -> detail.append(String.format(Locale.ROOT, "%.2fx", s)));
    if (p.fps() > 0) {
      detail.append(detail.isEmpty() ? "" : ", ").append(String.format(Locale.ROOT, "%.0f fps", p.fps()));
    }
    p.estimatedRemaining(total)
        .ifPresent(eta -> detail.append(detail.isEmpty() ? "" : ", ").append("ETA ").append(format(eta)));
    OptionalDouble percent = p.percentOf(total);
    return percent.isPresent()
        ? JobProgress.of(percent.getAsDouble(), detail.toString())
        : JobProgress.indeterminate(detail.isEmpty() ? format(p.outTime()) + " written" : detail.toString());
  }

  private static String format(Duration d) {
    return String.format(Locale.ROOT, "%d:%02d:%02d", d.toHours(), d.toMinutesPart(), d.toSecondsPart());
  }
}
