package com.metopsis.server.library;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/** What a source is in the library: a movie or an episode of a show. */
public sealed interface MediaIdentity {

  /** The kind, as layout templates and the API name it. */
  MediaKind kind();

  /**
   * A movie.
   *
   * @param year the release year, when known; it tells remakes apart ({@code Dune (1984)}, {@code
   *     Dune (2021)})
   */
  record Movie(String title, OptionalInt year) implements MediaIdentity {
    public Movie {
      title = requireText(title, "title");
      Objects.requireNonNull(year, "year");
      year.ifPresent(MediaIdentity::requireYear);
    }

    @Override
    public MediaKind kind() {
      return MediaKind.MOVIE;
    }
  }

  /**
   * An episode of a show.
   *
   * @param year the show's first year, when known; it tells shows of one name apart ({@code Doctor
   *     Who (2005)})
   * @param season 0 for specials
   * @param title the episode's own title, when known
   */
  record Episode(String show, OptionalInt year, int season, int episode, Optional<String> title) implements MediaIdentity {
    public Episode {
      show = requireText(show, "show");
      Objects.requireNonNull(year, "year");
      year.ifPresent(MediaIdentity::requireYear);
      if (season < 0 || season > 999) {
        throw new IllegalArgumentException("season must be 0 (specials) to 999, got " + season);
      }
      if (episode < 1 || episode > 9999) {
        throw new IllegalArgumentException("episode must be 1 to 9999, got " + episode);
      }
      title = Objects.requireNonNull(title, "title").map(String::strip).filter(t -> !t.isEmpty());
    }

    @Override
    public MediaKind kind() {
      return MediaKind.EPISODE;
    }
  }

  private static String requireText(String value, String what) {
    Objects.requireNonNull(value, what);
    String stripped = value.strip();
    if (stripped.isEmpty()) {
      throw new IllegalArgumentException(what + " must not be blank");
    }
    return stripped;
  }

  private static void requireYear(int year) {
    if (year < 1870 || year > 2999) {
      throw new IllegalArgumentException("year must be 1870 to 2999, got " + year);
    }
  }
}
