package com.metopsis.core.hls;

import com.metopsis.core.hls.PlaylistLines.Line;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Reads one master playlist. Each tag has its handler; a tag without one cannot be carried by the
 * model, so it is refused rather than dropped on the next write. Single use: it holds the playlist
 * being read.
 */
final class MasterPlaylistReader {

  private static final Set<String> MEDIA_ATTRIBUTES =
      Set.of("TYPE", "GROUP-ID", "NAME", "LANGUAGE", "DEFAULT", "AUTOSELECT", "FORCED", "CHANNELS", "URI");
  private static final Set<String> SESSION_KEY_ATTRIBUTES = Set.of("METHOD", "URI", "IV", "KEYFORMAT");
  private static final Set<String> VARIANT_ATTRIBUTES =
      Set.of("BANDWIDTH", "AVERAGE-BANDWIDTH", "CODECS", "RESOLUTION", "FRAME-RATE", "AUDIO", "SUBTITLES");

  /** Handles one tag line. */
  @FunctionalInterface
  private interface TagHandler {
    void handle(Line line);
  }

  private final Map<String, TagHandler> handlers =
      Map.of(
          "#EXT-X-VERSION", this::version,
          "#EXT-X-INDEPENDENT-SEGMENTS", line -> this.independent = true,
          "#EXT-X-MEDIA", this::media,
          "#EXT-X-STREAM-INF", this::streamInf,
          "#EXT-X-SESSION-KEY", this::sessionKey,
          "#EXTINF", MasterPlaylistReader::mediaPlaylistTag,
          "#EXT-X-TARGETDURATION", MasterPlaylistReader::mediaPlaylistTag,
          "#EXT-X-MEDIA-SEQUENCE", MasterPlaylistReader::mediaPlaylistTag);

  private int version = 1;
  private boolean independent;
  private final List<Rendition> renditions = new ArrayList<>();
  private final List<VariantStream> variants = new ArrayList<>();
  private final List<SessionKey> sessionKeys = new ArrayList<>();
  /** An {@code EXT-X-STREAM-INF} waiting for its URI line. */
  private AttributeList pendingVariant;

  MasterPlaylist read(String text) {
    for (Line line : PlaylistLines.of(text).afterHeader()) {
      if (!line.isBlank()) {
        accept(line);
      }
    }
    if (pendingVariant != null) {
      throw new PlaylistParseException(pendingVariant.line(), "the variant has no URI");
    }
    try {
      return new MasterPlaylist(version, independent, renditions, variants, sessionKeys);
    } catch (IllegalArgumentException e) {
      throw new PlaylistParseException(0, e.getMessage());
    }
  }

  private void accept(Line line) {
    if (pendingVariant != null) {
      variantUri(line);
    } else if (line.isTag()) {
      TagHandler handler = handlers.get(line.tag());
      if (handler == null) {
        throw new PlaylistParseException(line.number(), line.tag() + " is not supported, so this playlist cannot be rewritten");
      }
      handler.handle(line);
    } else if (!line.isComment()) {
      throw new PlaylistParseException(line.number(), "a URI without #EXT-X-STREAM-INF before it");
    }
  }

  // ---- tags ------------------------------------------------------------------------------------

  private void version(Line line) {
    try {
      version = Integer.parseInt(line.value().strip());
    } catch (NumberFormatException e) {
      throw new PlaylistParseException(line.number(), "EXT-X-VERSION must be a whole number, found '" + line.value() + "'");
    }
  }

  private static void mediaPlaylistTag(Line line) {
    throw new PlaylistParseException(line.number(), "this is a media playlist, not a master playlist");
  }

  private void sessionKey(Line line) {
    AttributeList a = AttributeList.parse(line.value(), line.number(), SESSION_KEY_ATTRIBUTES);
    try {
      sessionKeys.add(new SessionKey(a.required("METHOD"), a.required("URI"), a.optional("IV"), a.optional("KEYFORMAT")));
    } catch (IllegalArgumentException e) {
      throw new PlaylistParseException(line.number(), e.getMessage());
    }
  }

  private void streamInf(Line line) {
    pendingVariant = AttributeList.parse(line.value(), line.number(), VARIANT_ATTRIBUTES);
  }

  private void variantUri(Line line) {
    AttributeList a = pendingVariant;
    if (line.text().startsWith("#")) {
      throw new PlaylistParseException(line.number(), "expected the URI of the variant on line " + a.line());
    }
    pendingVariant = null;
    var resolution = a.resolution("RESOLUTION");
    var frameRate = a.decimal("FRAME-RATE");
    var codecs = a.list("CODECS");
    try {
      variants.add(
          new VariantStream(
              line.text(),
              a.requiredLong("BANDWIDTH"),
              a.optionalLong("AVERAGE-BANDWIDTH"),
              codecs,
              resolution,
              frameRate,
              a.optional("AUDIO"),
              a.optional("SUBTITLES")));
    } catch (IllegalArgumentException e) {
      throw new PlaylistParseException(a.line(), e.getMessage());
    }
  }

  private void media(Line line) {
    AttributeList a = AttributeList.parse(line.value(), line.number(), MEDIA_ATTRIBUTES);
    String typeName = a.required("TYPE");
    Rendition.Type type =
        Rendition.Type.fromAttribute(typeName)
            .orElseThrow(() -> new PlaylistParseException(line.number(), "EXT-X-MEDIA TYPE=" + typeName + " is not supported"));
    boolean isDefault = a.yesNo("DEFAULT", false);
    if (a.has("CHANNELS") && type != Rendition.Type.AUDIO) {
      throw new PlaylistParseException(line.number(), "CHANNELS on a subtitle rendition");
    }
    OptionalInt channels = a.integer("CHANNELS");
    if (a.has("FORCED") && type != Rendition.Type.SUBTITLES) {
      throw new PlaylistParseException(line.number(), "FORCED on an audio rendition");
    }
    try {
      renditions.add(
          new Rendition(
              type,
              a.required("GROUP-ID"),
              a.required("NAME"),
              a.optional("LANGUAGE"),
              isDefault,
              // DEFAULT=YES implies AUTOSELECT=YES (RFC 8216 4.3.4.1); absent, it follows DEFAULT
              a.yesNo("AUTOSELECT", isDefault),
              a.yesNo("FORCED", false),
              channels,
              // without a URI the audio is muxed into the variants: nothing this model can extend
              a.required("URI")));
    } catch (IllegalArgumentException e) {
      throw new PlaylistParseException(line.number(), e.getMessage());
    }
  }
}
