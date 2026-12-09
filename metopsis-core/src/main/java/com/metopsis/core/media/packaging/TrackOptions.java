package com.metopsis.core.media.packaging;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * How the tracks of a request that packages audio only or subtitles only are chosen and labelled:
 * the request behind adding a dub or a subtitle file to a package.
 *
 * <p>{@code language}, {@code name}, {@code title} and {@code forced} describe one track, so they
 * need exactly one selected (pick it with {@code track} when the source has several). {@code
 * makeDefault} applies to the first selected track.
 *
 * @param track 1-based position among the source's tracks of the kind (audio or subtitles)
 * @param languages subtitle languages to keep (ISO 639-2); audio uses {@link AudioSettings#languages()}
 * @param language the language to label the track with, for sources that carry none (an {@code .srt},
 *     a bare {@code .ac3}) or carry it wrong; ISO 639-1 or 639-2
 * @param name the folder name ({@code audio/<name>/}), when the language's is not wanted ({@code
 *     it-commentary})
 * @param title the name players show
 * @param makeDefault make it the group's default rendition
 * @param forced mark subtitles as forced (foreign dialogue only)
 */
public record TrackOptions(
    OptionalInt track,
    Set<String> languages,
    Optional<String> language,
    Optional<String> name,
    Optional<String> title,
    boolean makeDefault,
    boolean forced) {

  public TrackOptions {
    Objects.requireNonNull(track, "track");
    languages = Set.copyOf(languages);
    Objects.requireNonNull(language, "language");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(title, "title");
    if (track.isPresent() && track.getAsInt() < 1) {
      throw new IllegalArgumentException("track is 1-based");
    }
    if (track.isPresent() && !languages.isEmpty()) {
      throw new IllegalArgumentException("choose tracks by position or by language, not both");
    }
    if (name.isPresent() && !name.get().matches("[A-Za-z0-9_-]+")) {
      throw new IllegalArgumentException("name '" + name.get() + "': letters, digits, - and _ only (it is a folder name)");
    }
  }

  /** Every track, labelled from the source. */
  public static TrackOptions defaults() {
    return new TrackOptions(OptionalInt.empty(), Set.of(), Optional.empty(), Optional.empty(), Optional.empty(), false, false);
  }

  /** Whether anything here describes a single track. */
  public boolean describesOneTrack() {
    return language.isPresent() || name.isPresent() || title.isPresent() || forced;
  }

  public TrackOptions withTrack(int position) {
    return new TrackOptions(OptionalInt.of(position), languages, language, name, title, makeDefault, forced);
  }

  public TrackOptions withLanguages(Set<String> value) {
    return new TrackOptions(track, value, language, name, title, makeDefault, forced);
  }

  public TrackOptions withLanguage(String value) {
    return new TrackOptions(track, languages, Optional.of(value), name, title, makeDefault, forced);
  }

  public TrackOptions withName(String value) {
    return new TrackOptions(track, languages, language, Optional.of(value), title, makeDefault, forced);
  }

  public TrackOptions withTitle(String value) {
    return new TrackOptions(track, languages, language, name, Optional.of(value), makeDefault, forced);
  }

  public TrackOptions withDefault(boolean value) {
    return new TrackOptions(track, languages, language, name, title, value, forced);
  }

  public TrackOptions withForced(boolean value) {
    return new TrackOptions(track, languages, language, name, title, makeDefault, value);
  }
}
