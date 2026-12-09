package com.metopsis.core.media.packaging;

import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.internal.Languages;
import com.metopsis.core.media.internal.RenditionNames;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.SubtitleStream;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The subtitle tracks of a package, converted to WebVTT. Only text subtitles can be: bitmap ones
 * (PGS, DVD) are refused when chosen by position and skipped with a warning otherwise.
 */
final class SubtitleSelector extends TrackSelector<SubtitleStream, SubtitleRendition> {

  private final Optional<Duration> duration;

  SubtitleSelector(HlsRequest request, Optional<Duration> duration, List<String> warnings) {
    super(request, warnings);
    this.duration = duration;
  }

  @Override
  List<SubtitleStream> streams(ProbeResult probe) {
    return probe.subtitleStreams();
  }

  @Override
  String kind() {
    return "subtitle";
  }

  @Override
  List<Integer> picks() {
    return request.picks().subtitles();
  }

  @Override
  Set<String> languages() {
    return options.languages();
  }

  @Override
  SubtitleStream checked(SubtitleStream stream, int position) {
    if (!stream.isTextBased()) {
      throw new MediaPlanningException(
          "Subtitle track " + position + " (" + stream.header().codecName().orElse("?") + ") is bitmap-based and cannot become WebVTT");
    }
    return stream;
  }

  @Override
  List<SubtitleStream> whenNoLanguageMatches(List<SubtitleStream> all) {
    if (onlySubtitles()) {
      // subtitles only: a source without usable subtitles is a mistake, not something to skip
      throw new MediaPlanningException(
          all.isEmpty()
              ? "The source has no subtitle track"
              : "No subtitle track matches languages " + sorted(languages()) + "; the source has " + languagesOf(all));
    }
    return List.of();
  }

  @Override
  Optional<List<SubtitleStream>> usable(List<SubtitleStream> chosen) {
    if (chosen.isEmpty()) {
      return Optional.empty();
    }
    if (duration.isEmpty() && request.master().writesSubtitlePlaylists()) {
      warnings.add("Source duration unknown; subtitles skipped");
      return Optional.empty();
    }
    List<SubtitleStream> text = new ArrayList<>();
    for (SubtitleStream s : chosen) {
      if (s.isTextBased()) {
        text.add(s);
      } else {
        warnings.add(
            "Subtitle stream #" + s.index() + " (" + s.header().codecName().orElse("?") + ") is bitmap-based and cannot become WebVTT; skipped");
      }
    }
    if (text.isEmpty() && onlySubtitles()) {
      throw new MediaPlanningException("No text subtitle track: bitmap subtitles (PGS, DVD) cannot become WebVTT");
    }
    return Optional.of(text);
  }

  @Override
  List<SubtitleRendition> renditions(List<SubtitleStream> usable, List<SubtitleStream> all) {
    RenditionNames names = new RenditionNames();
    List<SubtitleRendition> renditions = new ArrayList<>();
    for (int i = 0; i < usable.size(); i++) {
      SubtitleStream s = usable.get(i);
      int ordinal = all.indexOf(s) + 1;
      Optional<String> language = language(s);
      boolean forced = options.forced() || s.header().isForced();
      String display = displayName(s, language, "Subtitles " + ordinal) + (forced && options.title().isEmpty() ? " (forced)" : "");
      renditions.add(
          new SubtitleRendition(
              names.folder(folder(language, ordinal, forced ? "-forced" : "")),
              s.index(),
              language.flatMap(Languages::toRfc5646),
              names.display(display),
              forced,
              options.makeDefault() && i == 0));
    }
    return renditions;
  }

  private boolean onlySubtitles() {
    return request.contents().equals(Set.of(HlsContent.SUBTITLES));
  }
}
