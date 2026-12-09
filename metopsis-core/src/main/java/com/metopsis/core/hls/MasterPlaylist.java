package com.metopsis.core.hls;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A multivariant ("master") playlist.
 *
 * @param version {@code EXT-X-VERSION}
 * @param independentSegments whether every segment starts with a key frame
 * @param sessionKeys {@code EXT-X-SESSION-KEY}s: the keys of an encrypted package
 */
public record MasterPlaylist(
    int version,
    boolean independentSegments,
    List<Rendition> renditions,
    List<VariantStream> variants,
    List<SessionKey> sessionKeys) {

  public MasterPlaylist {
    if (version < 1) {
      throw new IllegalArgumentException("version must be >= 1");
    }
    renditions = List.copyOf(renditions);
    variants = List.copyOf(variants);
    sessionKeys = List.copyOf(sessionKeys);
    if (variants.isEmpty()) {
      throw new IllegalArgumentException("A master playlist needs at least one variant");
    }
    validateGroups(renditions, variants);
  }

  /** A playlist of a package that is not encrypted. */
  public MasterPlaylist(int version, boolean independentSegments, List<Rendition> renditions, List<VariantStream> variants) {
    this(version, independentSegments, renditions, variants, List.of());
  }

  public MasterPlaylist withSessionKeys(List<SessionKey> value) {
    return new MasterPlaylist(version, independentSegments, renditions, variants, value);
  }

  private static void validateGroups(List<Rendition> renditions, List<VariantStream> variants) {
    Set<String> audio = groups(renditions, Rendition.Type.AUDIO);
    Set<String> subs = groups(renditions, Rendition.Type.SUBTITLES);
    for (VariantStream v : variants) {
      requireGroup(v.audioGroup(), audio, "AUDIO", v);
      requireGroup(v.subtitlesGroup(), subs, "SUBTITLES", v);
    }
    for (String group : audio) {
      long defaults =
          renditions.stream().filter(r -> r.groupId().equals(group) && r.isDefault()).count();
      if (defaults > 1) {
        throw new IllegalArgumentException("Group '" + group + "' has more than one DEFAULT rendition");
      }
    }
  }

  private static Set<String> groups(List<Rendition> renditions, Rendition.Type type) {
    return renditions.stream()
        .filter(r -> r.type() == type)
        .map(Rendition::groupId)
        .collect(Collectors.toSet());
  }

  private static void requireGroup(Optional<String> ref, Set<String> known, String kind, VariantStream v) {
    if (ref.isPresent() && !known.contains(ref.get())) {
      throw new IllegalArgumentException(
          "Variant " + v.uri() + " references unknown " + kind + " group '" + ref.get() + "'");
    }
  }
}
