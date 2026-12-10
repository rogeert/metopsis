package com.metopsis.core.media.packaging;

import com.metopsis.core.media.ladder.VideoRendition;
import java.util.List;

/** What a plan produces: its video ladder, audio tracks and subtitle tracks. */
record Renditions(List<VideoRendition> video, List<AudioRendition> audio, List<SubtitleRendition> subtitles) {

  Renditions {
    video = List.copyOf(video);
    audio = List.copyOf(audio);
    subtitles = List.copyOf(subtitles);
  }

  boolean isEmpty() {
    return video.isEmpty() && audio.isEmpty() && subtitles.isEmpty();
  }

  boolean hasMedia() {
    return !video.isEmpty() || !audio.isEmpty();
  }
}
