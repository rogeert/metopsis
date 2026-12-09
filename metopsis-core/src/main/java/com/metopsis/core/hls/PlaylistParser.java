package com.metopsis.core.hls;

import com.metopsis.core.hls.PlaylistLines.Line;
import java.math.BigDecimal;
import java.time.Duration;

/**
 * Reads playlists back into the model, so a package can be extended (another audio language, a
 * subtitle track) without being re-encoded.
 *
 * <p>Strict on purpose: a master playlist is read only if everything in it fits the model, because
 * it is read in order to be rewritten. A tag or attribute the model cannot carry ({@code
 * EXT-X-I-FRAME-STREAM-INF}, {@code CLOSED-CAPTIONS}, {@code CHANNELS="16/JOC"}, ...) is refused
 * with its line number instead of being dropped on the next write. Comments are not kept.
 */
public final class PlaylistParser {

  private PlaylistParser() {}

  /** @throws PlaylistParseException if the text is not a master playlist this model can carry */
  public static MasterPlaylist parseMaster(String text) {
    return new MasterPlaylistReader().read(text);
  }

  /**
   * The duration of a media playlist: the sum of its {@code EXTINF} durations.
   *
   * @throws PlaylistParseException if it is not a media playlist or has no segment
   */
  public static Duration mediaDuration(String text) {
    BigDecimal total = BigDecimal.ZERO;
    int segments = 0;
    for (Line line : PlaylistLines.of(text).afterHeader()) {
      if (line.tag().equals("#EXTINF")) {
        String value = line.value();
        int comma = value.indexOf(',');
        try {
          total = total.add(new BigDecimal(comma < 0 ? value : value.substring(0, comma)));
        } catch (NumberFormatException e) {
          throw new PlaylistParseException(line.number(), "EXTINF duration is not a number");
        }
        segments++;
      }
    }
    if (segments == 0) {
      throw new PlaylistParseException(0, "the playlist has no segment");
    }
    return Duration.ofNanos(total.movePointRight(9).longValue());
  }
}
