package com.metopsis.core.hls;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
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
    Rendition added = joining(master, group);
    List<VariantStream> variants = master.variants().stream().map(v -> referencing(v, group)).toList();
    return new MasterPlaylist(
        Math.max(master.version(), minVersion), master.independentSegments(), renditionsWith(master, added), variants,
        master.sessionKeys());
  }

  /**
   * The rendition as it joins {@code group}: a name unique in the group, and the default when asked,
   * or, for audio, when the group has none. Subtitles are default only when asked: a default
   * subtitle track is shown to every viewer.
   */
  private Rendition joining(MasterPlaylist master, String group) {
    List<Rendition> groupMates =
        master.renditions().stream()
            .filter(r -> r.type() == rendition.type() && r.groupId().equals(group) && !replaces(r))
            .toList();
    String name = rendition.name();
    for (int n = 2; isTaken(groupMates, name); n++) {
      name = rendition.name() + " " + n;
    }
    boolean groupHasDefault = groupMates.stream().anyMatch(Rendition::isDefault);
    boolean isDefault = rendition.isDefault() || (rendition.type() == Rendition.Type.AUDIO && !groupHasDefault);
    return new Rendition(
        rendition.type(), group, name, rendition.language(), isDefault, rendition.autoselect() || isDefault,
        rendition.forced(), rendition.channels(), rendition.uri());
  }

  /**
   * The master's renditions with {@code added} in place of the one it replaces, or after the last
   * of its type; a new default takes the default from the others of its group.
   */
  private List<Rendition> renditionsWith(MasterPlaylist master, Rendition added) {
    List<Rendition> out = new ArrayList<>();
    for (Rendition r : master.renditions()) {
      boolean demoted = added.isDefault() && r.isDefault() && r.type() == added.type() && r.groupId().equals(added.groupId());
      out.add(demoted ? r.withDefault(false) : r);
    }
    int replaced = indexOf(out, this::replaces);
    if (replaced >= 0) {
      out.set(replaced, added);
    } else {
      out.add(insertionPoint(out, added.type()), added);
    }
    return out;
  }

  private boolean replaces(Rendition r) {
    return r.type() == rendition.type() && sameUri(r.uri(), rendition.uri());
  }

  private VariantStream referencing(VariantStream v, String group) {
    Rendition.Type type = rendition.type();
    long extra = type.groupOf(v).isPresent() ? 0 : bandwidth;
    List<String> allCodecs = new ArrayList<>(v.codecs());
    codecs.stream().filter(c -> !allCodecs.contains(c)).forEach(allCodecs::add);
    OptionalLong average = v.averageBandwidth().isPresent() ? OptionalLong.of(v.averageBandwidth().getAsLong() + extra) : OptionalLong.empty();
    VariantStream widened =
        new VariantStream(
            v.uri(), v.bandwidth() + extra, average, allCodecs, v.resolution(), v.frameRate(), v.audioGroup(), v.subtitlesGroup());
    return type.withGroup(widened, group);
  }

  /**
   * Checks that renditions of a type can be added to a master: its variants all reference the same
   * group of the type, or none does.
   *
   * @throws IllegalArgumentException naming the groups, when they do not
   */
  public static void requireMergeable(MasterPlaylist master, Rendition.Type type) {
    List<Optional<String>> groups = master.variants().stream().map(type::groupOf).distinct().toList();
    if (groups.size() > 1) {
      throw new IllegalArgumentException(
          "its variants use different " + type.label() + " groups ("
              + groups.stream().map(g -> g.map(id -> "\"" + id + "\"").orElse("none")).collect(Collectors.joining(", "))
              + "); a track can be added only when all of them use one");
    }
  }

  private static boolean sameUri(String a, String b) {
    return a.toLowerCase(Locale.ROOT).equals(b.toLowerCase(Locale.ROOT));
  }

  private static boolean isTaken(List<Rendition> renditions, String name) {
    return renditions.stream().anyMatch(r -> r.name().equals(name));
  }

  /** The group the variants reference for a type, else the one its renditions are in. */
  private static Optional<String> existingGroup(MasterPlaylist master, Rendition.Type type) {
    return master.variants().stream()
        .map(type::groupOf)
        .flatMap(Optional::stream)
        .findFirst()
        .or(() -> master.renditions().stream().filter(r -> r.type() == type).map(Rendition::groupId).findFirst());
  }

  private static int indexOf(List<Rendition> renditions, Predicate<Rendition> test) {
    for (int i = 0; i < renditions.size(); i++) {
      if (test.test(renditions.get(i))) {
        return i;
      }
    }
    return -1;
  }

  /** After the last rendition of the type; the first subtitles go after all audio. */
  private static int insertionPoint(List<Rendition> renditions, Rendition.Type type) {
    int last = -1;
    for (int i = 0; i < renditions.size(); i++) {
      Rendition.Type t = renditions.get(i).type();
      if (t == type || (type == Rendition.Type.SUBTITLES && t == Rendition.Type.AUDIO)) {
        last = i;
      }
    }
    return last + 1;
  }
}
