package com.metopsis.server.api.view;

import java.util.List;
import java.util.Objects;

/**
 * An HLS packaging plan.
 *
 * @param key the job's key in the job file
 * @param type the task type: {@code hls}, {@code hls-audio} or {@code hls-subtitles}
 * @param master {@code write} (a new package) or {@code merge} (tracks added to the package's
 *     existing master)
 * @param hardware the video encoder's hardware; null when no video is packaged
 * @param codec the video codec; null when no video is packaged
 * @param audio rendition names, e.g. {@code it}
 * @param subtitles rendition names, e.g. {@code it} or {@code it-forced}
 */
public record PlanView(
    String key,
    String type,
    String source,
    String output,
    String master,
    @Nullable String hardware,
    @Nullable String codec,
    String strategy,
    List<VideoRenditionView> video,
    List<String> audio,
    List<String> subtitles,
    List<PlanStepView> steps,
    List<String> warnings) {

  public PlanView {
    Objects.requireNonNull(key, "key");
    video = List.copyOf(video);
    audio = List.copyOf(audio);
    subtitles = List.copyOf(subtitles);
    steps = List.copyOf(steps);
    warnings = List.copyOf(warnings);
  }
}
