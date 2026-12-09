package com.metopsis.server.library;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guesses what a file is from its name and its folders, the way people and release groups name
 * them: {@code Show.Name.S01E03.Episode.Title.1080p.WEB-DL.mkv}, {@code Show - 1x03.mkv}, {@code
 * Shows/Show (2005)/Season 1/S01E03.mkv}, {@code Movie.Title.2010.1080p.BluRay.x264.mkv}, {@code
 * Movies/Movie Title (2010)/movie.mkv}. An episode needs a marker ({@code S01E03}, {@code 1x03}):
 * a bare {@code 03.mkv} is not guessed.
 *
 * <p>A guess, not a lookup: the UI shows it pre-filled for the user to correct. Release words
 * ({@code 1080p}, {@code BluRay}, {@code x265}) end a title; the last year that is not the first
 * word is the year ({@code 1917 (2019)} is {@code 1917}, 2019; {@code 2001 A Space Odyssey} has
 * none).
 */
public final class NameParser {

  private static final Pattern SEASON_EPISODE =
      Pattern.compile("(?i)(?<![a-z0-9])s(\\d{1,3})[ ._-]?e(\\d{1,4})(?:[ ._-]?-?e\\d{1,4})*(?![0-9])");
  private static final Pattern CROSS = Pattern.compile("(?i)(?<![a-z0-9])(\\d{1,2})x(\\d{2,3})(?![0-9])");
  private static final Pattern YEAR = Pattern.compile("(?<![0-9])((?:19|20)\\d{2})(?![0-9])");
  private static final Pattern SEASON_FOLDER =
      Pattern.compile("(?i)^(?:(?:season|series|stagione|staffel|saison|temporada|s)[ ._-]*\\d{1,3}|specials)$");
  private static final Pattern BRACKETED = Pattern.compile("\\[[^\\]]*\\]|\\{[^}]*\\}");
  private static final Pattern RESOLUTION = Pattern.compile("(?i)\\d{3,4}[pi]");
  private static final Pattern LEADING = Pattern.compile("^[\\s\\-_.,:;)\\]}]+");
  private static final Pattern TRAILING = Pattern.compile("[\\s\\-_.,:;(\\[{]+$");
  private static final Set<String> RELEASE_WORDS =
      Set.of(
          "4k", "uhd", "bluray", "blu-ray", "bdrip", "brrip", "bdremux", "remux", "web-dl", "webdl", "webrip", "hdtv",
          "hdrip", "dvdrip", "x264", "x265", "h264", "h265", "hevc", "avc", "xvid", "aac", "ac3", "eac3", "dts", "dts-hd",
          "truehd", "atmos", "ddp5", "dd5", "hdr", "hdr10", "dv", "10bit", "8bit", "proper", "repack", "unrated",
          "remastered", "internal");

  private NameParser() {}

  /**
   * What {@code file} probably is, or empty when its name says too little (no title left once
   * release words are removed, or an episode marker with no show name in it or its folders).
   */
  public static Optional<MediaIdentity> identify(Path file) {
    String stem = stem(file.getFileName().toString());
    Matcher marker = episodeMarker(stem);
    if (marker != null) {
      int season = Integer.parseInt(marker.group(1));
      int episode = Integer.parseInt(marker.group(2));
      if (episode >= 1 && season <= 999) {
        TitleYear show = titleYear(stem.substring(0, marker.start()));
        if (show.title().isEmpty()) {
          show = showFromFolders(file.getParent());
        }
        if (show.title().isEmpty()) {
          return Optional.empty();
        }
        // an episode title can be all release words (S01E03.1080p): none of it is kept then
        String title = trim(untilReleaseWord(normalize(stem.substring(marker.end())), false));
        return Optional.of(new MediaIdentity.Episode(show.title(), show.year(), season, episode, Optional.of(title)));
      }
    }
    TitleYear movie = titleYear(stem);
    Path parent = file.getParent();
    if (movie.year().isEmpty() && parent != null && parent.getFileName() != null) {
      // Movies/Inception (2010)/inception.mkv: the folder is better named than the file
      TitleYear folder = titleYear(parent.getFileName().toString());
      if (folder.year().isPresent() && !folder.title().isEmpty()) {
        movie = folder;
      }
    }
    if (movie.title().isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new MediaIdentity.Movie(movie.title(), movie.year()));
  }

  private static Matcher episodeMarker(String stem) {
    Matcher m = SEASON_EPISODE.matcher(stem);
    if (m.find()) {
      return m;
    }
    m = CROSS.matcher(stem);
    return m.find() ? m : null;
  }

  /** {@code Shows/Doctor Who (2005)/Season 1/S01E01.mkv}: season folders are skipped. */
  private static TitleYear showFromFolders(Path folder) {
    for (int up = 0; folder != null && folder.getFileName() != null && up < 3; up++, folder = folder.getParent()) {
      String name = folder.getFileName().toString().strip();
      if (!SEASON_FOLDER.matcher(name).matches()) {
        return titleYear(name);
      }
    }
    return new TitleYear("", OptionalInt.empty());
  }

  /** @param title the text before the year, release words removed */
  private record TitleYear(String title, OptionalInt year) {}

  private static TitleYear titleYear(String raw) {
    // the first word is kept even if it looks like a release word: a film can be called 1080p
    String text = untilReleaseWord(normalize(raw), true);
    Matcher m = YEAR.matcher(text);
    int at = -1;
    String year = null;
    while (m.find()) {
      if (!text.substring(0, m.start()).isBlank()) {
        at = m.start();
        year = m.group(1);
      }
    }
    String title = trim(at >= 0 ? text.substring(0, at) : text);
    return new TitleYear(title, year == null ? OptionalInt.empty() : OptionalInt.of(Integer.parseInt(year)));
  }

  /** Brackets ({@code [YTS]}) dropped; scene names ({@code Movie.Title.2010}) get their spaces back. */
  private static String normalize(String raw) {
    String text = BRACKETED.matcher(raw).replaceAll(" ").strip();
    text = text.contains(" ") ? text.replace('_', ' ') : text.replace('.', ' ').replace('_', ' ');
    return text.replaceAll("\\s+", " ").strip();
  }

  private static String untilReleaseWord(String text, boolean keepFirst) {
    String[] words = text.split(" ");
    StringBuilder kept = new StringBuilder();
    for (int i = 0; i < words.length; i++) {
      String word = words[i].replaceAll("^[(\\[]+|[)\\]]+$", "").toLowerCase(Locale.ROOT);
      if ((i > 0 || !keepFirst) && (RELEASE_WORDS.contains(word) || RESOLUTION.matcher(word).matches())) {
        break;
      }
      if (i > 0) {
        kept.append(' ');
      }
      kept.append(words[i]);
    }
    return kept.toString();
  }

  private static String trim(String text) {
    return TRAILING.matcher(LEADING.matcher(text).replaceAll("")).replaceAll("");
  }

  private static String stem(String fileName) {
    int dot = fileName.lastIndexOf('.');
    return dot > 0 && fileName.length() - dot <= 6 && fileName.substring(dot + 1).matches("[A-Za-z0-9]+")
        ? fileName.substring(0, dot)
        : fileName;
  }
}
