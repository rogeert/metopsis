package com.metopsis.jobs.task;

import com.metopsis.core.command.FFmpegCommand;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Run FFmpeg. Stored as the rendered argument list, so it serializes trivially and a job file can
 * carry a hand-written command.
 *
 * @param arguments everything after the {@code ffmpeg} executable
 * @param directories created before FFmpeg starts
 * @param mediaDuration duration of the media written, for progress percentages
 */
public record FFmpegTask(List<String> arguments, List<Path> directories, Optional<Duration> mediaDuration)
    implements TaskPayload {

  public static final String TYPE = "ffmpeg";

  public FFmpegTask {
    arguments = List.copyOf(arguments);
    directories = List.copyOf(directories);
    Objects.requireNonNull(mediaDuration);
    if (arguments.isEmpty()) {
      throw new IllegalArgumentException("No FFmpeg arguments");
    }
  }

  public static FFmpegTask of(FFmpegCommand command) {
    return new FFmpegTask(command.toArguments(), List.of(), Optional.empty());
  }

  public FFmpegTask withMediaDuration(Duration value) {
    return new FFmpegTask(arguments, directories, Optional.of(value));
  }

  @Override
  public String type() {
    return TYPE;
  }
}
