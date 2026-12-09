package com.metopsis.core.hls;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * An alternative rendition ({@code EXT-X-MEDIA}): an audio track or subtitle track that variants
 * reference through their group.
 *
 * @param language RFC 5646 tag, e.g. {@code it}
 * @param channels audio channel count ({@code CHANNELS}); audio only
 * @param forced subtitles only ({@code FORCED=YES})
 */
public record Rendition(
    Type type,
    String groupId,
    String name,
    Optional<String> language,
    boolean isDefault,
    boolean autoselect,
    boolean forced,
    OptionalInt channels,
    String uri) {

  public enum Type {
    AUDIO,
    SUBTITLES
  }

  public Rendition {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(groupId, "groupId");
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(language, "language");
    Objects.requireNonNull(channels, "channels");
    Objects.requireNonNull(uri, "uri");
    if (forced && type != Type.SUBTITLES) {
      throw new IllegalArgumentException("FORCED applies to subtitles only");
    }
    if (isDefault && !autoselect) {
      throw new IllegalArgumentException("A DEFAULT rendition must also be AUTOSELECT (RFC 8216 4.3.4.1)");
    }
  }

  public static Rendition audio(
      String groupId, String name, Optional<String> language, boolean isDefault, int channels, String uri) {
    return new Rendition(Type.AUDIO, groupId, name, language, isDefault, true, false, OptionalInt.of(channels), uri);
  }

  public static Rendition subtitles(
      String groupId, String name, Optional<String> language, boolean isDefault, boolean forced, String uri) {
    return new Rendition(Type.SUBTITLES, groupId, name, language, isDefault, true, forced, OptionalInt.empty(), uri);
  }
}
