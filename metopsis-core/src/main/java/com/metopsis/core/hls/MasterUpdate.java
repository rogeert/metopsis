package com.metopsis.core.hls;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * An audio or subtitle rendition to add to an existing master playlist: how a package gains a
 * language after it was made. Pure, so the merge is testable without files.
 *
 * <p>The rendition replaces the one with the same {@code URI} (adding Italian again re-encodes
 * {@code audio/it} and keeps one entry: reruns are idempotent); otherwise it is added after the
 * renditions of its type. URIs are compared ignoring case: {@code audio/IT} and {@code audio/it}
 * are one folder on Windows and macOS. It joins the group the variants already use for its type (a
 * package from another tool may call it {@code aud}), and every variant is made to reference that
 * group, so a master whose variants use several groups of the type, or some none, is refused
 * ({@link #requireMergeable}): one group for all would silently take tracks away from variants.
 *
 * @param rendition the rendition; its group id is used only when the playlist has no group of its
 *     type yet
 * @param codecs RFC 6381 codec strings a variant must list for this rendition to play ({@code
 *     mp4a.40.2}); none for subtitles
 * @param bandwidth bits per second the rendition adds to a variant that had no rendition of its
 *     type before (0 for subtitles). With a group already there, the variants' figures stay: the
 *     group's renditions share one encoding setting
 * @param minVersion the {@code EXT-X-VERSION} the rendition's media needs (fMP4 segments: 7)
 */
public record MasterUpdate(Rendition rendition, List<String> codecs, long bandwidth, int minVersion) {

  public MasterUpdate {
    Objects.requireNonNull(rendition, "rendition");
    codecs = List.copyOf(codecs);
    if (bandwidth < 0) {
      throw new IllegalArgumentException("bandwidth must be >= 0");
    }
    if (minVersion < 1) {
      throw new IllegalArgumentException("minVersion must be >= 1");
    }
  }

  /** @throws IllegalArgumentException when a rendition of the type cannot be added (see the class) */
  public MasterPlaylist applyTo(MasterPlaylist master) {
    Rendition.Type type = rendition.type();
    requireMergeable(master, type);
    String group = existingGroup(master, type).orElse(rendition.groupId());

    List<Rendition> others =
        master.renditions().stream().filter(r -> !(r.type() == type && sameUri(r.uri(), rendition.uri()))).toList();
    Set<String> takenNames =
        others.stream().filter(r -> r.type() == type && r.groupId().equals(group)).map(Rendition::name).collect(Collectors.toSet());
    String name = rendition.name();
    for (int n = 2; takenNames.contains(name); n++) {
      name = rendition.name() + " " + n;
    }
    boolean otherDefault = others.stream().anyMatch(r -> r.type() == type && r.groupId().equals(group) && r.isDefault());
    // an audio group keeps one default: the new one if asked, or if the group has none. Subtitles
    // are default only when asked: a default subtitle track is shown to every viewer
    boolean isDefault = rendition.isDefault() || (type == Rendition.Type.AUDIO && !otherDefault);
    Rendition added =
        new Rendition(
            type, group, name, rendition.language(), isDefault, rendition.autoselect() || isDefault,
            rendition.forced(), rendition.channels(), rendition.uri());

    List<Rendition> renditions = new ArrayList<>();
    int replaced = indexOf(master.renditions(), type, rendition.uri());
    int insertAt = replaced >= 0 ? replaced : lastIndexOf(master.renditions(), type) + 1;
    for (int i = 0; i < master.renditions().size(); i++) {
      if (i == insertAt) {
        renditions.add(added);
      }
      Rendition r = master.renditions().get(i);
      if (i == replaced) {
        continue;
      }
      boolean sameGroup = r.type() == type && r.groupId().equals(group);
      renditions.add(isDefault && sameGroup && r.isDefault() ? withoutDefault(r) : r);
    }
    if (insertAt >= master.renditions().size()) {
      renditions.add(added);
    }

    List<VariantStream> variants = master.variants().stream().map(v -> referencing(v, type, group)).toList();
    return new MasterPlaylist(Math.max(master.version(), minVersion), master.independentSegments(), renditions, variants);
  }

  private VariantStream referencing(VariantStream v, Rendition.Type type, String group) {
    Optional<String> current = type == Rendition.Type.AUDIO ? v.audioGroup() : v.subtitlesGroup();
    long extra = current.isPresent() ? 0 : bandwidth;
    List<String> allCodecs = new ArrayList<>(v.codecs());
    codecs.stream().filter(c -> !allCodecs.contains(c)).forEach(allCodecs::add);
    OptionalLong average = v.averageBandwidth().isPresent() ? OptionalLong.of(v.averageBandwidth().getAsLong() + extra) : OptionalLong.empty();
    return new VariantStream(
        v.uri(),
        v.bandwidth() + extra,
        average,
        allCodecs,
        v.resolution(),
        v.frameRate(),
        type == Rendition.Type.AUDIO ? Optional.of(group) : v.audioGroup(),
        type == Rendition.Type.SUBTITLES ? Optional.of(group) : v.subtitlesGroup());
  }

  /**
   * Checks that renditions of a type can be added to a master: its variants all reference the same
   * group of the type, or none does.
   *
   * @throws IllegalArgumentException naming the groups, when they do not
   */
  public static void requireMergeable(MasterPlaylist master, Rendition.Type type) {
    List<Optional<String>> groups =
        master.variants().stream().map(v -> type == Rendition.Type.AUDIO ? v.audioGroup() : v.subtitlesGroup()).distinct().toList();
    if (groups.size() > 1) {
      String what = type == Rendition.Type.AUDIO ? "audio" : "subtitles";
      throw new IllegalArgumentException(
          "its variants use different " + what + " groups ("
              + groups.stream().map(g -> g.map(id -> "\"" + id + "\"").orElse("none")).collect(Collectors.joining(", "))
              + "); a track can be added only when all of them use one");
    }
  }

  private static boolean sameUri(String a, String b) {
    return a.toLowerCase(Locale.ROOT).equals(b.toLowerCase(Locale.ROOT));
  }

  /** The group the variants reference for a type, else the one its renditions are in. */
  private static Optional<String> existingGroup(MasterPlaylist master, Rendition.Type type) {
    return master.variants().stream()
        .map(v -> type == Rendition.Type.AUDIO ? v.audioGroup() : v.subtitlesGroup())
        .flatMap(Optional::stream)
        .findFirst()
        .or(() -> master.renditions().stream().filter(r -> r.type() == type).map(Rendition::groupId).findFirst());
  }

  private static int indexOf(List<Rendition> renditions, Rendition.Type type, String uri) {
    for (int i = 0; i < renditions.size(); i++) {
      if (renditions.get(i).type() == type && sameUri(renditions.get(i).uri(), uri)) {
        return i;
      }
    }
    return -1;
  }

  /** After the last rendition of the type, or after all audio for the first subtitles. */
  private static int lastIndexOf(List<Rendition> renditions, Rendition.Type type) {
    int last = -1;
    for (int i = 0; i < renditions.size(); i++) {
      Rendition.Type t = renditions.get(i).type();
      if (t == type || (type == Rendition.Type.SUBTITLES && t == Rendition.Type.AUDIO)) {
        last = i;
      }
    }
    return last;
  }

  private static Rendition withoutDefault(Rendition r) {
    return new Rendition(r.type(), r.groupId(), r.name(), r.language(), false, r.autoselect(), r.forced(), r.channels(), r.uri());
  }
}
