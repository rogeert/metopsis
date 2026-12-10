package com.metopsis.core.media.packaging;

import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.internal.Languages;
import com.metopsis.core.media.internal.RenditionNames;
import com.metopsis.core.probe.AudioStream;
import com.metopsis.core.probe.ProbeResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The audio tracks of a package: one rendition per track, one of them the default. */
final class AudioSelector extends TrackSelector<AudioStream, AudioRendition> {

  AudioSelector(HlsRequest request, List<String> warnings) {
    super(request, warnings);
  }

  @Override
  List<AudioStream> streams(ProbeResult probe) {
    return probe.audioStreams();
  }

  @Override
  String kind() {
    return "audio";
  }

  @Override
  List<Integer> picks() {
    return request.picks().audio();
  }

  @Override
  Set<String> languages() {
    return request.audio().languages();
  }

  @Override
  List<AudioStream> whenNoLanguageMatches(List<AudioStream> all) {
    if (all.isEmpty()) {
      return all;
    }
    if (!packagesVideo()) {
      // audio is all this request is for: keeping other languages would be a surprise
      throw new MediaPlanningException(
          "No audio track matches languages " + sorted(languages()) + "; the source has " + languagesOf(all));
    }
    warnings.add("No audio track matches languages " + languages() + "; keeping all " + all.size());
    return all;
  }

  @Override
  Optional<List<AudioStream>> usable(List<AudioStream> chosen) {
    if (chosen.isEmpty() && !packagesVideo()) {
      throw new MediaPlanningException("The source has no audio track");
    }
    return Optional.of(chosen);
  }

  @Override
  List<AudioRendition> renditions(List<AudioStream> usable, List<AudioStream> all) {
    int defaultIndex = options.makeDefault() ? 0 : request.master().takesDefaultsFromSource() ? sourceDefault(usable) : -1;
    RenditionNames names = new RenditionNames();
    List<AudioRendition> renditions = new ArrayList<>();
    for (int i = 0; i < usable.size(); i++) {
      AudioStream a = usable.get(i);
      Optional<String> language = language(a);
      int ordinal = i + 1;
      renditions.add(
          new AudioRendition(
              names.folder(folder(language, ordinal, "")),
              a.index(),
              language.flatMap(Languages::toRfc5646),
              names.display(displayName(a, language, "Audio " + ordinal)),
              i == defaultIndex));
    }
    return renditions;
  }

  private boolean packagesVideo() {
    return request.includes(HlsContent.VIDEO);
  }

  /** The source's default track, else the first. */
  private static int sourceDefault(List<AudioStream> selected) {
    for (int i = 0; i < selected.size(); i++) {
      if (selected.get(i).header().isDefault()) {
        return i;
      }
    }
    return 0;
  }
}
