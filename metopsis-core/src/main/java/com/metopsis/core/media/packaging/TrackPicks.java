package com.metopsis.core.media.packaging;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Exactly which tracks of the source a new package takes, by kind: the user's picks, where
 * languages ({@link AudioSettings#languages()}) cannot tell two Italian tracks apart.
 *
 * <p>Positions are 1-based among the source's streams of the kind, in source order, as {@code
 * metopsis probe} and the Sources page number them; for video, cover art is skipped. An empty pick
 * of a kind means the planner's usual choice (the first video, every audio track, every text
 * subtitle track).
 *
 * @param video the video track to package
 * @param audio the audio tracks to package
 * @param subtitles the subtitle tracks to package (text only: image subtitles cannot become WebVTT)
 */
public record TrackPicks(OptionalInt video, List<Integer> audio, List<Integer> subtitles) {

  public TrackPicks {
    Objects.requireNonNull(video, "video");
    audio = List.copyOf(audio);
    subtitles = List.copyOf(subtitles);
    if (video.isPresent() && video.getAsInt() < 1) {
      throw new IllegalArgumentException("the video track is 1-based, got " + video.getAsInt());
    }
    requirePositions(audio, "audio");
    requirePositions(subtitles, "subtitle");
  }

  private static void requirePositions(List<Integer> positions, String kind) {
    Set<Integer> seen = new HashSet<>();
    for (int p : positions) {
      if (p < 1) {
        throw new IllegalArgumentException(kind + " tracks are 1-based, got " + p);
      }
      if (!seen.add(p)) {
        throw new IllegalArgumentException(kind + " track " + p + " is picked twice");
      }
    }
  }

  /** No picks: the planner chooses as it always has. */
  public static TrackPicks none() {
    return new TrackPicks(OptionalInt.empty(), List.of(), List.of());
  }

  public boolean isEmpty() {
    return video.isEmpty() && audio.isEmpty() && subtitles.isEmpty();
  }

  public TrackPicks withVideo(int position) {
    return new TrackPicks(OptionalInt.of(position), audio, subtitles);
  }

  public TrackPicks withAudio(List<Integer> positions) {
    return new TrackPicks(video, positions, subtitles);
  }

  public TrackPicks withSubtitles(List<Integer> positions) {
    return new TrackPicks(video, audio, positions);
  }
}
