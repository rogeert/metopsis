package com.metopsis.core.probe;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Everything FFprobe reported about one input. */
public record ProbeResult(Format format, List<StreamInfo> streams, List<Chapter> chapters) {

  public ProbeResult {
    Objects.requireNonNull(format);
    streams = List.copyOf(streams);
    chapters = List.copyOf(chapters);
  }

  public List<VideoStream> videoStreams() {
    return streams.stream()
        .filter(VideoStream.class::isInstance)
        .map(VideoStream.class::cast)
        .toList();
  }

  public List<AudioStream> audioStreams() {
    return streams.stream()
        .filter(AudioStream.class::isInstance)
        .map(AudioStream.class::cast)
        .toList();
  }

  public List<SubtitleStream> subtitleStreams() {
    return streams.stream()
        .filter(SubtitleStream.class::isInstance)
        .map(SubtitleStream.class::cast)
        .toList();
  }

  /** The first real video stream: attached pictures (cover art) are skipped. */
  public Optional<VideoStream> primaryVideo() {
    return videoStreams().stream().filter(v -> !v.isAttachedPicture()).findFirst();
  }

  /** Container duration, falling back to the longest stream duration. */
  public Optional<Duration> duration() {
    return format
        .duration()
        .or(
            () ->
                streams.stream()
                    .map(s -> s.header().duration())
                    .flatMap(Optional::stream)
                    .max(Duration::compareTo));
  }
}
