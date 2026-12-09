package com.metopsis.core.hls;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Renders playlists as RFC 8216 text. Attribute quoting follows section 4.2 of the RFC. */
public final class PlaylistWriter {

  private PlaylistWriter() {}

  public static String write(MasterPlaylist playlist) {
    StringBuilder sb = new StringBuilder("#EXTM3U\n");
    sb.append("#EXT-X-VERSION:").append(playlist.version()).append('\n');
    if (playlist.independentSegments()) {
      sb.append("#EXT-X-INDEPENDENT-SEGMENTS\n");
    }
    if (!playlist.renditions().isEmpty()) {
      sb.append('\n');
    }
    for (Rendition r : playlist.renditions()) {
      List<String> attrs = new ArrayList<>();
      attrs.add("TYPE=" + r.type().name());
      attrs.add("GROUP-ID=" + quoted(r.groupId()));
      attrs.add("NAME=" + quoted(r.name()));
      r.language().ifPresent(l -> attrs.add("LANGUAGE=" + quoted(l)));
      attrs.add("DEFAULT=" + yesNo(r.isDefault()));
      attrs.add("AUTOSELECT=" + yesNo(r.autoselect()));
      if (r.type() == Rendition.Type.SUBTITLES) {
        attrs.add("FORCED=" + yesNo(r.forced()));
      }
      r.channels().ifPresent(c -> attrs.add("CHANNELS=" + quoted(Integer.toString(c))));
      attrs.add("URI=" + quoted(r.uri()));
      sb.append("#EXT-X-MEDIA:").append(String.join(",", attrs)).append('\n');
    }
    for (VariantStream v : playlist.variants()) {
      List<String> attrs = new ArrayList<>();
      attrs.add("BANDWIDTH=" + v.bandwidth());
      v.averageBandwidth().ifPresent(b -> attrs.add("AVERAGE-BANDWIDTH=" + b));
      if (!v.codecs().isEmpty()) {
        attrs.add("CODECS=" + quoted(String.join(",", v.codecs())));
      }
      v.resolution().ifPresent(r -> attrs.add("RESOLUTION=" + r));
      v.frameRate().ifPresent(f -> attrs.add("FRAME-RATE=" + decimal(f, 3)));
      v.audioGroup().ifPresent(g -> attrs.add("AUDIO=" + quoted(g)));
      v.subtitlesGroup().ifPresent(g -> attrs.add("SUBTITLES=" + quoted(g)));
      sb.append('\n').append("#EXT-X-STREAM-INF:").append(String.join(",", attrs)).append('\n');
      sb.append(v.uri()).append('\n');
    }
    return sb.toString();
  }

  public static String write(MediaPlaylist playlist) {
    StringBuilder sb = new StringBuilder("#EXTM3U\n");
    sb.append("#EXT-X-VERSION:").append(playlist.version()).append('\n');
    sb.append("#EXT-X-TARGETDURATION:").append(playlist.targetDurationSeconds()).append('\n');
    sb.append("#EXT-X-MEDIA-SEQUENCE:0\n");
    sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n");
    for (MediaPlaylist.Segment s : playlist.segments()) {
      double seconds = s.duration().toNanos() / 1e9;
      sb.append("#EXTINF:").append(decimal(seconds, 6)).append(",\n");
      sb.append(s.uri()).append('\n');
    }
    sb.append("#EXT-X-ENDLIST\n");
    return sb.toString();
  }

  private static String quoted(String value) {
    if (value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
      throw new IllegalArgumentException("Quoted-string attributes cannot contain '\"' or line breaks: " + value);
    }
    return '"' + value + '"';
  }

  private static String yesNo(boolean value) {
    return value ? "YES" : "NO";
  }

  private static String decimal(double value, int scale) {
    return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).toPlainString();
  }
}
