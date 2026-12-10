package com.metopsis.core.hls;

/** Renders playlists as RFC 8216 text. Attribute quoting follows section 4.2 of the RFC. */
public final class PlaylistWriter {

  private PlaylistWriter() {}

  public static String write(MasterPlaylist playlist) {
    StringBuilder sb = header(playlist.version());
    if (playlist.independentSegments()) {
      sb.append("#EXT-X-INDEPENDENT-SEGMENTS\n");
    }
    for (SessionKey k : playlist.sessionKeys()) {
      sb.append("#EXT-X-SESSION-KEY:").append(attributes(k)).append('\n');
    }
    if (!playlist.renditions().isEmpty()) {
      sb.append('\n');
    }
    for (Rendition r : playlist.renditions()) {
      sb.append("#EXT-X-MEDIA:").append(attributes(r)).append('\n');
    }
    for (VariantStream v : playlist.variants()) {
      sb.append('\n').append("#EXT-X-STREAM-INF:").append(attributes(v)).append('\n');
      sb.append(v.uri()).append('\n');
    }
    return sb.toString();
  }

  public static String write(MediaPlaylist playlist) {
    StringBuilder sb = header(playlist.version());
    sb.append("#EXT-X-TARGETDURATION:").append(playlist.targetDurationSeconds()).append('\n');
    sb.append("#EXT-X-MEDIA-SEQUENCE:0\n");
    sb.append("#EXT-X-PLAYLIST-TYPE:VOD\n");
    for (MediaPlaylist.Segment s : playlist.segments()) {
      double seconds = s.duration().toNanos() / 1e9;
      sb.append("#EXTINF:").append(AttributeList.Builder.decimal(seconds, 6)).append(",\n");
      sb.append(s.uri()).append('\n');
    }
    sb.append("#EXT-X-ENDLIST\n");
    return sb.toString();
  }

  private static StringBuilder header(int version) {
    return new StringBuilder("#EXTM3U\n#EXT-X-VERSION:").append(version).append('\n');
  }

  private static AttributeList.Builder attributes(Rendition r) {
    AttributeList.Builder a =
        new AttributeList.Builder()
            .plain("TYPE", r.type().name())
            .quoted("GROUP-ID", r.groupId())
            .quoted("NAME", r.name())
            .quoted("LANGUAGE", r.language())
            .yesNo("DEFAULT", r.isDefault())
            .yesNo("AUTOSELECT", r.autoselect());
    if (r.type() == Rendition.Type.SUBTITLES) {
      a.yesNo("FORCED", r.forced());
    }
    r.channels().ifPresent(c -> a.quoted("CHANNELS", Integer.toString(c)));
    return a.quoted("URI", r.uri());
  }

  private static AttributeList.Builder attributes(SessionKey k) {
    AttributeList.Builder a = new AttributeList.Builder().plain("METHOD", k.method()).quoted("URI", k.uri());
    k.iv().ifPresent(iv -> a.plain("IV", iv));
    return a.quoted("KEYFORMAT", k.keyFormat());
  }

  private static AttributeList.Builder attributes(VariantStream v) {
    AttributeList.Builder a = new AttributeList.Builder().plain("BANDWIDTH", v.bandwidth());
    v.averageBandwidth().ifPresent(b -> a.plain("AVERAGE-BANDWIDTH", b));
    if (!v.codecs().isEmpty()) {
      a.quoted("CODECS", String.join(",", v.codecs()));
    }
    v.resolution().ifPresent(r -> a.plain("RESOLUTION", r));
    v.frameRate().ifPresent(f -> a.decimal("FRAME-RATE", f, 3));
    return a.quoted("AUDIO", v.audioGroup()).quoted("SUBTITLES", v.subtitlesGroup());
  }
}
