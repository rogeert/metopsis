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
    return toBuilder().track(OptionalInt.of(position)).build();
  }

  public TrackOptions withLanguages(Set<String> value) {
    return toBuilder().languages(value).build();
  }

  public TrackOptions withLanguage(String value) {
    return toBuilder().language(Optional.of(value)).build();
  }

  public TrackOptions withName(String value) {
    return toBuilder().name(Optional.of(value)).build();
  }

  public TrackOptions withTitle(String value) {
    return toBuilder().title(Optional.of(value)).build();
  }

  public TrackOptions withDefault(boolean value) {
    return toBuilder().makeDefault(value).build();
  }

  public TrackOptions withForced(boolean value) {
    return toBuilder().forced(value).build();
  }

  /** A builder holding these options' values, to change several at once. */
  public Builder toBuilder() {
    return new Builder(this);
  }

  /** Collects changes to track options; {@link #build()} validates them together. */
  public static final class Builder {
    private OptionalInt track;
    private Set<String> languages;
    private Optional<String> language;
    private Optional<String> name;
    private Optional<String> title;
    private boolean makeDefault;
    private boolean forced;

    private Builder(TrackOptions from) {
      this.track = from.track;
      this.languages = from.languages;
      this.language = from.language;
      this.name = from.name;
      this.title = from.title;
      this.makeDefault = from.makeDefault;
      this.forced = from.forced;
    }

    public Builder track(OptionalInt value) {
      this.track = value;
      return this;
    }

    public Builder languages(Set<String> value) {
      this.languages = value;
      return this;
    }

    public Builder language(Optional<String> value) {
      this.language = value;
      return this;
    }

    public Builder name(Optional<String> value) {
      this.name = value;
      return this;
    }

    public Builder title(Optional<String> value) {
      this.title = value;
      return this;
    }

    public Builder makeDefault(boolean value) {
      this.makeDefault = value;
      return this;
    }

    public Builder forced(boolean value) {
      this.forced = value;
      return this;
    }

    /** @throws IllegalArgumentException when the values do not make a valid TrackOptions */
    public TrackOptions build() {
      return new TrackOptions(track, languages, language, name, title, makeDefault, forced);
    }
  }
}
