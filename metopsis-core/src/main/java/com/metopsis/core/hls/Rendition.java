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

  /** The two kinds of rendition, and where each one meets a variant. */
  public enum Type {
    AUDIO("audio") {
      @Override
      public Optional<String> groupOf(VariantStream variant) {
        return variant.audioGroup();
      }

      @Override
      public VariantStream withGroup(VariantStream v, String group) {
        return new VariantStream(
            v.uri(), v.bandwidth(), v.averageBandwidth(), v.codecs(), v.resolution(), v.frameRate(), Optional.of(group), v.subtitlesGroup());
      }
    },
    SUBTITLES("subtitles") {
      @Override
      public Optional<String> groupOf(VariantStream variant) {
        return variant.subtitlesGroup();
      }

      @Override
      public VariantStream withGroup(VariantStream v, String group) {
        return new VariantStream(
            v.uri(), v.bandwidth(), v.averageBandwidth(), v.codecs(), v.resolution(), v.frameRate(), v.audioGroup(), Optional.of(group));
      }
    };

    private final String label;

    Type(String label) {
      this.label = label;
    }

    /** The group of this type a variant references ({@code AUDIO=} or {@code SUBTITLES=}). */
    public abstract Optional<String> groupOf(VariantStream variant);

    /** The variant referencing {@code group} for this type. */
    public abstract VariantStream withGroup(VariantStream variant, String group);

    /** Lower case, for messages: {@code audio}, {@code subtitles}. */
    public String label() {
      return label;
    }

    /** The type of an {@code EXT-X-MEDIA TYPE=} value this model carries. */
    static Optional<Type> fromAttribute(String value) {
      return switch (value) {
        case "AUDIO" -> Optional.of(AUDIO);
        case "SUBTITLES" -> Optional.of(SUBTITLES);
        default -> Optional.empty();
      };
    }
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

  public Rendition withDefault(boolean value) {
    return new Rendition(type, groupId, name, language, value, autoselect || value, forced, channels, uri);
  }

  public Rendition withName(String value) {
    return new Rendition(type, groupId, value, language, isDefault, autoselect, forced, channels, uri);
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
