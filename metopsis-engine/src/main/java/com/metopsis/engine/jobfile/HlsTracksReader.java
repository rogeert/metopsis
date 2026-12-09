package com.metopsis.engine.jobfile;

import com.metopsis.engine.jobfile.JobFile.TaskDefinition;
import com.metopsis.engine.jobfile.internal.YamlNode;
import com.metopsis.core.media.packaging.AudioSettings;
import com.metopsis.core.media.packaging.HlsContent;
import com.metopsis.core.media.packaging.SegmentFormat;
import com.metopsis.core.media.packaging.TrackOptions;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * {@code type: hls-audio} and {@code type: hls-subtitles}: tracks of {@code input} added to the
 * package in {@code output}.
 */
final class HlsTracksReader implements TaskReader {

  private static final Pattern LANGUAGE = Pattern.compile("[A-Za-z]{2,3}");
  private static final Pattern FOLDER = Pattern.compile("[A-Za-z0-9_-]+");

  private final HlsContent content;

  HlsTracksReader(HlsContent content) {
    this.content = content;
  }

  @Override
  public Optional<TaskDefinition> read(YamlNode task, FilePaths paths) {
    YamlNode t =
        content == HlsContent.AUDIO
            ? task.allowOnly("type", "input", "output", "track", "languages", "language", "name", "title",
                "default", "replace", "bitrate", "channels", "sampleRate", "segmentDuration", "segmentFormat")
            : task.allowOnly("type", "input", "output", "track", "languages", "language", "name", "title",
                "default", "forced", "replace");
    Optional<Path> input = t.requiredString("input").map(paths::resolve);
    Optional<Path> output = t.requiredString("output").map(paths::resolve);
    TrackOptions tracks = TrackOptions.defaults();
    Optional<Integer> track = t.integer("track", 1, 99);
    List<String> languages = t.stringList("languages");
    if (track.isPresent() && !languages.isEmpty()) {
      t.problems().add(t.path("languages"), "choose tracks by position (track) or by language (languages), not both");
    } else if (track.isPresent()) {
      tracks = tracks.withTrack(track.get());
    }
    tracks = labels(t, tracks);
    AudioSettings audio = AudioSettings.defaults();
    if (content == HlsContent.AUDIO) {
      audio = HlsValues.audioSettings(t, track.isPresent() ? Set.of() : Set.copyOf(languages));
    } else if (track.isEmpty()) {
      tracks = tracks.withLanguages(Set.copyOf(languages));
    }
    Duration segment = HlsValues.segmentDuration(t);
    HlsValues.checkSegmentDuration(t, segment);
    SegmentFormat format = HlsValues.segmentFormat(t);
    if (input.isEmpty() || output.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new TaskDefinition.HlsTracks(input.get(), output.get(), content, audio, tracks, segment, format, t.bool("replace").orElse(false)));
  }

  /** {@code language}, {@code name}, {@code title}, {@code default} and {@code forced}: how the track is labelled. */
  private static TrackOptions labels(YamlNode t, TrackOptions tracks) {
    TrackOptions out = tracks;
    Optional<String> language = t.string("language");
    if (language.isPresent()) {
      if (LANGUAGE.matcher(language.get()).matches()) {
        out = out.withLanguage(language.get().toLowerCase(Locale.ROOT));
      } else {
        t.problems().add(t.path("language"), "an ISO 639 code: ita, it, eng, ...");
      }
    }
    Optional<String> name = t.string("name");
    if (name.isPresent()) {
      if (FOLDER.matcher(name.get()).matches()) {
        out = out.withName(name.get());
      } else {
        t.problems().add(t.path("name"), "a folder name: letters, digits, - and _ only");
      }
    }
    Optional<String> title = t.string("title");
    if (title.isPresent() && title.get().contains("\"")) {
      t.problems().add(t.path("title"), "cannot contain '\"' (it is quoted in the playlist)");
    } else if (title.isPresent()) {
      out = out.withTitle(title.get());
    }
    return out.withDefault(t.bool("default").orElse(false)).withForced(t.bool("forced").orElse(false));
  }
}
