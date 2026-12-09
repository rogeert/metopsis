package com.metopsis.core.media.packaging;

import com.metopsis.core.media.MediaPlanningException;
import com.metopsis.core.media.internal.Languages;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.probe.StreamInfo;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Chooses the source tracks of one kind and names their renditions (template method). A track is
 * chosen by position ({@code track}), by the picks made in a UI, or by language; the kinds differ
 * in what happens when nothing matches, which tracks are usable, and how a rendition is named.
 *
 * @param <S> the stream type
 * @param <R> the rendition type
 */
abstract sealed class TrackSelector<S extends StreamInfo, R> permits AudioSelector, SubtitleSelector {

  private static final Set<String> NO_LANGUAGE = Set.of("und", "zxx", "mis", "mul");

  protected final HlsRequest request;
  protected final TrackOptions options;
  protected final List<String> warnings;

  TrackSelector(HlsRequest request, List<String> warnings) {
    this.request = request;
    this.options = request.tracks();
    this.warnings = warnings;
  }

  /** The renditions to package, in source order. */
  final List<R> select(ProbeResult probe) {
    List<S> all = streams(probe);
    List<S> chosen;
    if (options.track().isPresent()) {
      chosen = List.of(checked(nth(all, options.track().getAsInt()), options.track().getAsInt()));
    } else if (!picks().isEmpty()) {
      chosen = picks().stream().sorted().map(p -> checked(nth(all, p), p)).toList();
    } else {
      chosen = byLanguage(all);
    }
    Optional<List<S>> usable = usable(chosen);
    if (usable.isEmpty()) {
      return List.of();
    }
    if (options.describesOneTrack() && usable.get().size() != 1) {
      throw new MediaPlanningException(
          "language, name, title and forced describe one track, and " + usable.get().size() + " " + kind()
              + " tracks are selected: choose one with 'track'");
    }
    return renditions(usable.get(), all);
  }

  // ---- what the kinds supply -------------------------------------------------------------------

  abstract List<S> streams(ProbeResult probe);

  /** {@code audio} or {@code subtitle}, for messages. */
  abstract String kind();

  /** 1-based positions picked in a UI; empty when none were. */
  abstract List<Integer> picks();

  /** The languages to keep when nothing was picked; empty keeps every track. */
  abstract Set<String> languages();

  /** A track chosen by position: refused here if it cannot be packaged. */
  S checked(S stream, int position) {
    return stream;
  }

  /** No track has a wanted language: what to package instead (or fail). */
  abstract List<S> whenNoLanguageMatches(List<S> all);

  /** The chosen tracks that can be packaged; empty to package none of this kind, silently. */
  abstract Optional<List<S>> usable(List<S> chosen);

  abstract List<R> renditions(List<S> usable, List<S> all);

  // ---- shared ----------------------------------------------------------------------------------

  /** The track's language: the one set on the request, else the source's tag. */
  Optional<String> language(S stream) {
    return options.language().or(() -> stream.header().language());
  }

  /** The player-menu name: the title set, the source's (unless a language was set), the language. */
  String displayName(S stream, Optional<String> language, String fallback) {
    return options.title()
        // a language set here overrides the source's labels, its title included
        .or(() -> options.language().isPresent() ? Optional.empty() : stream.header().title())
        .or(() -> language.flatMap(Languages::displayName))
        .orElse(fallback);
  }

  /** The folder: the name set, else the language's, else the track's position; then {@code suffix}. */
  String folder(Optional<String> language, int ordinal, String suffix) {
    return options.name().orElseGet(() -> languageFolder(language).orElse(Integer.toString(ordinal)) + suffix);
  }

  static String languagesOf(List<? extends StreamInfo> streams) {
    return streams.stream().map(s -> s.header().language().orElse("und")).toList().toString();
  }

  static List<String> sorted(Set<String> values) {
    return values.stream().sorted().toList();
  }

  /**
   * The folder of a language: ISO 639-1 ({@code ita} → {@code it}), else the ISO 639-2 tag as
   * found ({@code haw}). Tags that name no language ({@code und}, {@code zxx}, {@code mis},
   * {@code mul}) give none: the track is numbered, like one without a tag.
   */
  static Optional<String> languageFolder(Optional<String> language) {
    return language
        .filter(l -> !NO_LANGUAGE.contains(l.strip().toLowerCase(Locale.ROOT)))
        .map(l -> Languages.toRfc5646(l).orElse(l.strip().toLowerCase(Locale.ROOT)));
  }

  private List<S> byLanguage(List<S> all) {
    Set<String> wanted =
        languages().stream().map(l -> Languages.toRfc5646(l).orElse(l.toLowerCase(Locale.ROOT))).collect(Collectors.toSet());
    List<S> matching =
        wanted.isEmpty()
            ? all
            : all.stream().filter(s -> s.header().language().flatMap(Languages::toRfc5646).map(wanted::contains).orElse(false)).toList();
    return matching.isEmpty() ? whenNoLanguageMatches(all) : matching;
  }

  private S nth(List<S> streams, int position) {
    if (position > streams.size()) {
      throw new MediaPlanningException(
          "The source has " + streams.size() + " " + kind() + (streams.size() == 1 ? " track" : " tracks") + "; track " + position + " does not exist");
    }
    return streams.get(position - 1);
  }
}
