package com.metopsis.server.library;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The folders sources are picked from, by name ({@code inbox → D:/Media/inbox}). Every path a
 * client sends is relative to a root and is resolved here, so browsing and probing cannot reach
 * outside the roots: {@code ..} is refused, and so is a link whose target is outside its root
 * (checked on the real path).
 */
public final class MediaRoots {

  /** Listings stop here; a folder with more entries says so ({@link Listing#truncated()}). */
  public static final int MAX_ENTRIES = 5000;

  private static final Map<String, EntryKind> KINDS = kinds();

  /**
   * @param name what clients call it: letters, digits, {@code -} and {@code _}
   * @param path an existing folder
   */
  public record Root(String name, Path path) {
    public Root {
      Objects.requireNonNull(name, "name");
      Objects.requireNonNull(path, "path");
      if (!name.matches("[A-Za-z0-9_-]+")) {
        throw new IllegalArgumentException("a media root's name is letters, digits, - and _, got '" + name + "'");
      }
      if (!path.isAbsolute()) {
        throw new IllegalArgumentException("media root '" + name + "' must be an absolute path, got " + path);
      }
      path = path.normalize();
    }
  }

  /** What an entry is, from its extension: what the UI shows, and whether it can be inspected. */
  public enum EntryKind {
    DIRECTORY,
    VIDEO,
    AUDIO,
    SUBTITLE,
    OTHER
  }

  /** @param path relative to the root, with {@code /} separators */
  public record Entry(String name, String path, EntryKind kind, long size, Instant modified) {}

  /**
   * @param path the folder, relative to the root ({@code ""} for the root itself)
   * @param truncated whether there were more than {@link #MAX_ENTRIES} entries
   */
  public record Listing(Root root, String path, List<Entry> entries, boolean truncated) {
    public Listing {
      entries = List.copyOf(entries);
    }
  }

  private final List<Root> roots;

  /** @throws IllegalArgumentException when two roots share a name */
  public MediaRoots(List<Root> roots) {
    this.roots = List.copyOf(roots);
    Set<String> names = new HashSet<>();
    for (Root r : this.roots) {
      if (!names.add(r.name().toLowerCase(Locale.ROOT))) {
        throw new IllegalArgumentException("two media roots are named '" + r.name() + "'");
      }
    }
  }

  public List<Root> roots() {
    return roots;
  }

  public Optional<Root> root(String name) {
    return roots.stream().filter(r -> r.name().equalsIgnoreCase(name)).findFirst();
  }

  /**
   * The real path of {@code relative} inside root {@code name}.
   *
   * @throws SourceAccessException when the root is unknown, the path leaves it, or does not exist
   */
  public Path resolve(String name, String relative) {
    Root root = root(name).orElseThrow(() -> new SourceAccessException(SourceAccessException.Reason.NOT_FOUND, "no media root named '" + name + "'"));
    String rel = Objects.requireNonNullElse(relative, "").replace('\\', '/');
    while (rel.startsWith("/")) {
      rel = rel.substring(1);
    }
    for (String segment : rel.split("/")) {
      if (segment.equals("..")) {
        throw new SourceAccessException(SourceAccessException.Reason.OUTSIDE_ROOT, "'..' is not allowed: paths stay inside the media root");
      }
    }
    if (rel.matches("^[A-Za-z]:.*")) {
      throw new SourceAccessException(SourceAccessException.Reason.OUTSIDE_ROOT, "paths are relative to the media root");
    }
    try {
      Path rootReal = root.path().toRealPath();
      Path real;
      try {
        real = root.path().resolve(rel).normalize().toRealPath();
      } catch (InvalidPathException e) {
        throw new SourceAccessException(SourceAccessException.Reason.NOT_FOUND, "'" + rel + "' is not a path on this server: " + e.getReason());
      }
      if (!real.startsWith(rootReal)) {
        throw new SourceAccessException(SourceAccessException.Reason.OUTSIDE_ROOT, rel + " leads outside the media root '" + root.name() + "'");
      }
      return real;
    } catch (NoSuchFileException e) {
      throw new SourceAccessException(SourceAccessException.Reason.NOT_FOUND, "'" + rel + "' does not exist in media root '" + root.name() + "'");
    } catch (IOException e) {
      throw new SourceAccessException(SourceAccessException.Reason.UNREADABLE, "cannot read '" + rel + "' in media root '" + root.name() + "': " + e.getMessage());
    }
  }

  /** A file of a root: the root, and the path relative to it with {@code /} separators. */
  public record Located(Root root, String path) {}

  /**
   * The root an absolute path is in: how a job's input (a path on the server) is checked before it
   * is opened. The real path is compared, so a link cannot lead out of a root.
   *
   * @throws SourceAccessException when the path is relative, missing, or in no root
   */
  public Located locate(String absolute) {
    Path path;
    try {
      path = Path.of(Objects.requireNonNull(absolute, "absolute").strip());
    } catch (InvalidPathException e) {
      throw new SourceAccessException(SourceAccessException.Reason.NOT_FOUND, "'" + absolute + "' is not a path on this server: " + e.getReason());
    }
    if (!path.isAbsolute()) {
      throw new SourceAccessException(SourceAccessException.Reason.OUTSIDE_ROOT, "'" + absolute + "' is not an absolute path");
    }
    Path real;
    try {
      real = path.toRealPath();
    } catch (NoSuchFileException e) {
      throw new SourceAccessException(SourceAccessException.Reason.NOT_FOUND, absolute + " does not exist");
    } catch (IOException e) {
      throw new SourceAccessException(SourceAccessException.Reason.UNREADABLE, "cannot read " + absolute + ": " + e.getMessage());
    }
    for (Root root : roots) {
      try {
        Path rootReal = root.path().toRealPath();
        if (real.startsWith(rootReal)) {
          return new Located(root, relativeOf(rootReal, real));
        }
      } catch (IOException e) {
        // a root that is gone: not this one
      }
    }
    throw new SourceAccessException(
        SourceAccessException.Reason.OUTSIDE_ROOT, absolute + " is in none of the server's source folders: only their files are inspected");
  }

  /**
   * The folder {@code relative} of root {@code name}: folders first, then files, by name ignoring
   * case. Hidden entries (a leading {@code .}) are left out.
   *
   * @throws SourceAccessException as {@link #resolve}, or when the path is not a folder
   */
  public Listing list(String name, String relative) {
    Root root = root(name).orElseThrow(() -> new SourceAccessException(SourceAccessException.Reason.NOT_FOUND, "no media root named '" + name + "'"));
    Path folder = resolve(name, relative);
    if (!Files.isDirectory(folder)) {
      throw new SourceAccessException(SourceAccessException.Reason.NOT_A_FOLDER, "'" + relative + "' is a file, not a folder");
    }
    Path rootReal;
    try {
      rootReal = root.path().toRealPath();
    } catch (IOException e) {
      throw new SourceAccessException(SourceAccessException.Reason.UNREADABLE, "cannot read media root '" + root.name() + "': " + e.getMessage());
    }
    List<Entry> entries = new ArrayList<>();
    boolean truncated = false;
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder)) {
      for (Path p : stream) {
        String fileName = p.getFileName().toString();
        if (fileName.startsWith(".")) {
          continue;
        }
        if (entries.size() == MAX_ENTRIES) {
          truncated = true;
          break;
        }
        Optional<Entry> entry = entry(p, fileName, rootReal);
        entry.ifPresent(entries::add);
      }
    } catch (IOException e) {
      throw new SourceAccessException(SourceAccessException.Reason.UNREADABLE, "cannot list '" + relative + "': " + e.getMessage());
    }
    entries.sort(Comparator.comparing((Entry e) -> e.kind() != EntryKind.DIRECTORY).thenComparing(e -> e.name().toLowerCase(Locale.ROOT)));
    return new Listing(root, relativeOf(rootReal, folder), entries, truncated);
  }

  /** An entry, or none for a link leading outside the root (it would be refused when opened). */
  private static Optional<Entry> entry(Path p, String fileName, Path rootReal) {
    try {
      Path real = p.toRealPath();
      if (!real.startsWith(rootReal)) {
        return Optional.empty();
      }
      BasicFileAttributes a = Files.readAttributes(real, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      EntryKind kind = a.isDirectory() ? EntryKind.DIRECTORY : kindOf(fileName);
      return Optional.of(new Entry(fileName, relativeOf(rootReal, real), kind, a.isDirectory() ? 0 : a.size(), a.lastModifiedTime().toInstant()));
    } catch (IOException e) {
      // a broken link, or an entry deleted while listing
      return Optional.empty();
    }
  }

  /** From the extension; {@code OTHER} for anything not media. */
  public static EntryKind kindOf(String fileName) {
    int dot = fileName.lastIndexOf('.');
    return dot < 0 ? EntryKind.OTHER : KINDS.getOrDefault(fileName.substring(dot + 1).toLowerCase(Locale.ROOT), EntryKind.OTHER);
  }

  private static String relativeOf(Path rootReal, Path real) {
    return rootReal.relativize(real).toString().replace('\\', '/');
  }

  private static Map<String, EntryKind> kinds() {
    Map<String, EntryKind> m = new java.util.HashMap<>();
    for (String e : List.of("mkv", "mp4", "m4v", "mov", "avi", "ts", "m2ts", "mts", "webm", "wmv", "flv", "mpg", "mpeg", "vob", "ogv", "3gp")) {
      m.put(e, EntryKind.VIDEO);
    }
    for (String e : List.of("mka", "m4a", "mp3", "flac", "ac3", "eac3", "ec3", "dts", "thd", "opus", "ogg", "oga", "wav", "aac", "wma", "alac", "aiff")) {
      m.put(e, EntryKind.AUDIO);
    }
    for (String e : List.of("srt", "ass", "ssa", "vtt", "sup", "sub", "idx", "mks")) {
      m.put(e, EntryKind.SUBTITLE);
    }
    return Map.copyOf(m);
  }
}
