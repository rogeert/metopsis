package com.metopsis.api;

import java.util.List;
import java.util.Objects;

/**
 * An HLS packaging plan.
 *
 * @param key the job's key in the job file
 * @param audio rendition names, e.g. {@code it}
 * @param subtitles rendition names, e.g. {@code it} or {@code it-forced}
 */
public record PlanView(
    String key,
    String source,
    String output,
    String hardware,
    String codec,
    String strategy,
    List<VideoRenditionView> video,
    List<String> audio,
    List<String> subtitles,
    List<String> warnings) {

  public PlanView {
    Objects.requireNonNull(key, "key");
    video = List.copyOf(video);
    audio = List.copyOf(audio);
    subtitles = List.copyOf(subtitles);
    warnings = List.copyOf(warnings);
  }
}
