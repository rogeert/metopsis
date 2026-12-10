package com.metopsis.server.playback;

import com.metopsis.server.api.view.PlaybackPackageView;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The HLS packages under the media root nginx serves: every {@code master.m3u8}, within bounds
 * (depth, count), skipping hidden folders ({@code .clear} work folders among them) and not
 * following links. Paths that come back from clients are resolved here, inside the root only.
 */
public final class PlaybackPackages {

  public static final String MASTER = "master.m3u8";
  static final int MAX_DEPTH = 10;
  static final int MAX_PACKAGES = 2000;
  private static final int MAX_MASTER_BYTES = 1 << 20;

  /** @param truncated whether the walk stopped at {@link #MAX_PACKAGES} */
  public record Listing(List<PlaybackPackageView> packages, boolean truncated) {
    public Listing {
      packages = List.copyOf(packages);
    }
  }

  /** A master playlist inside the root. @param path relative, with {@code /} separators */
  public record Resolved(Path file, String path, String prefix, String defaultContentId, boolean encrypted) {}

  private final Path root;
  private final Optional<String> movieFolder;
  private final Optional<String> episodeFolder;
  private final String defaultPrefix;
  private final String packageFolder;

  /**
   * @param movieFolderTemplate the library's: its first literal folder ({@code movies}) makes a
   *     package's prefix {@code movie}
   * @param episodeFolderTemplate likewise for {@code episode}
   * @param packageFolder the library's package folder, left out of titles
   */
  public PlaybackPackages(Path root, String movieFolderTemplate, String episodeFolderTemplate, String packageFolder, String defaultPrefix) {
    this.packageFolder = Objects.requireNonNull(packageFolder);
    this.root = root.toAbsolutePath().normalize();
    this.movieFolder = literalHead(movieFolderTemplate);
    this.episodeFolder = literalHead(episodeFolderTemplate);
    this.defaultPrefix = Objects.requireNonNull(defaultPrefix);
  }

  public Path root() {
    return root;
  }

  public Listing list() {
    List<PlaybackPackageView> found = new ArrayList<>();
    boolean[] truncated = {false};
    if (!Files.isDirectory(root)) {
      return new Listing(List.of(), false);
    }
    try {
      Files.walkFileTree(
          root,
          Set.of(),
          MAX_DEPTH,
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
              return !dir.equals(root) && dir.getFileName().toString().startsWith(".") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
              if (!attrs.isRegularFile() || !file.getFileName().toString().equals(MASTER)) {
                return FileVisitResult.CONTINUE;
              }
              if (found.size() >= MAX_PACKAGES) {
                truncated[0] = true;
                return FileVisitResult.TERMINATE;
              }
              String path = relative(file);
              if (path.contains("?")) {
                return FileVisitResult.SKIP_SIBLINGS; // nginx cannot serve it: see resolve
              }
              found.add(
                  new PlaybackPackageView(
                      path, title(path), prefixOf(path), defaultContentId(path), encrypted(file), attrs.lastModifiedTime().toInstant()));
              return FileVisitResult.SKIP_SIBLINGS;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) {
              return FileVisitResult.CONTINUE; // unreadable folders are not listed
            }
          });
    } catch (IOException e) {
      throw new PlaybackException(PlaybackException.Reason.UNREADABLE, "cannot list the media root: " + e.getMessage());
    }
    found.sort(Comparator.comparing(PlaybackPackageView::path));
    return new Listing(found, truncated[0]);
  }

  /**
   * A master playlist by its path relative to the root.
   *
   * @throws PlaybackException {@code NOT_FOUND} when it is not a master playlist inside the root
   *     (the same answer for "outside" and "missing": a client learns nothing about the disk)
   */
  public Resolved resolve(String path) {
    // '?' cannot be served: nginx would split the internal redirect at it
    if (path.isBlank() || path.startsWith("/") || path.contains("\\") || path.contains("?") || !path.endsWith(".m3u8")) {
      throw notFound(path);
    }
    for (String segment : path.split("/", -1)) {
      if (segment.isEmpty() || segment.startsWith(".")) {
        throw notFound(path);
      }
    }
    Path file;
    try {
      file = root.resolve(path).normalize();
    } catch (InvalidPathException e) {
      throw notFound(path);
    }
    try {
      if (!file.startsWith(root) || !Files.isRegularFile(file) || !file.toRealPath().startsWith(root.toRealPath())) {
        throw notFound(path);
      }
    } catch (IOException e) {
      throw notFound(path);
    }
    return new Resolved(file, path, prefixOf(path), defaultContentId(path), encrypted(file));
  }

  String prefixOf(String path) {
    String first = path.substring(0, Math.max(0, path.indexOf('/')));
    if (movieFolder.filter(first::equals).isPresent()) {
      return "movie";
    }
    if (episodeFolder.filter(first::equals).isPresent()) {
      return "episode";
    }
    return defaultPrefix;
  }

  /** Six digits from a hash of the path: short, and the same every time for one package. */
  static String defaultContentId(String path) {
    try {
      byte[] hash = MessageDigest.getInstance("SHA-256").digest(path.getBytes(StandardCharsets.UTF_8));
      long n = ((hash[0] & 0xFFL) << 24) | ((hash[1] & 0xFFL) << 16) | ((hash[2] & 0xFFL) << 8) | (hash[3] & 0xFFL);
      return Long.toString(100_000 + n % 900_000);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** {@code movies/Heat (1995)/hls/master.m3u8} → {@code Heat (1995)}; episodes keep their season and episode folders. */
  String title(String path) {
    List<String> parts = new ArrayList<>(List.of(path.split("/")));
    parts.removeLast(); // master.m3u8
    if (parts.size() > 1 && !prefixOf(path).equals(defaultPrefix)) {
      parts.removeFirst(); // movies, shows
    }
    if (parts.size() > 1 && parts.getLast().equals(packageFolder)) {
      parts.removeLast();
    }
    return parts.isEmpty() ? path : String.join("/", parts);
  }

  private String relative(Path file) {
    return root.relativize(file).toString().replace('\\', '/');
  }

  /** Whether the master announces a key: a bounded read, the file is small. */
  static boolean encrypted(Path master) {
    try (InputStream in = Files.newInputStream(master)) {
      String text = new String(in.readNBytes(MAX_MASTER_BYTES), StandardCharsets.UTF_8);
      return text.lines().anyMatch(line -> line.startsWith("#EXT-X-SESSION-KEY:") && !line.contains("METHOD=NONE"));
    } catch (IOException e) {
      return false; // listed as clear; nginx answers for itself
    }
  }

  /** The template's leading literal folder: {@code movies/{title}} → {@code movies}. */
  static Optional<String> literalHead(String template) {
    int slash = template.indexOf('/');
    if (slash <= 0) {
      return Optional.empty();
    }
    String head = template.substring(0, slash);
    return head.matches("[^{}\\[\\]]+") ? Optional.of(head) : Optional.empty();
  }

  private static PlaybackException notFound(String path) {
    return new PlaybackException(PlaybackException.Reason.NOT_FOUND, "no package at " + path);
  }
}
