package com.metopsis.server.library;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Where a title's outputs go: a folder per title under {@code root} (from the kind's folder
 * template), the HLS package in {@code packageFolder} inside it, and extracted files beside the
 * package, named from the kind's file template.
 *
 * <pre>{@code
 * /media/library/shows/Severance/s01/e03/              <- the title's folder
 * /media/library/shows/Severance/s01/e03/hls/          <- master.m3u8, video/, audio/, sub/
 * /media/library/shows/Severance/s01/e03/Severance - S01E03.it.srt   <- an extracted file
 * }</pre>
 *
 * @param root absolute; templates are relative to it
 * @param packageFolder the package's folder inside the title's ({@code hls}); empty puts the
 *     package in the title's folder itself
 */
public record LibraryLayout(Path root, String packageFolder, Templates templates) {

  /** The default package folder. */
  public static final String PACKAGE_FOLDER = "hls";

  public LibraryLayout {
    Objects.requireNonNull(root, "root");
    if (!root.isAbsolute()) {
      throw new IllegalArgumentException("the library root must be absolute, got " + root);
    }
    root = root.normalize();
    Objects.requireNonNull(packageFolder, "packageFolder");
    packageFolder = packageFolder.strip();
    if (!packageFolder.isEmpty()
        && (!packageFolder.matches("[^/\\\\<>:\"|?*\\x00-\\x1F]+") || packageFolder.equals(".") || packageFolder.equals(".."))) {
      throw new IllegalArgumentException("the package folder is one folder name (or empty), got '" + packageFolder + "'");
    }
    Objects.requireNonNull(templates, "templates");
  }

  /** {@code root} with the default package folder and templates. */
  public static LibraryLayout at(Path root) {
    return new LibraryLayout(root.toAbsolutePath(), PACKAGE_FOLDER, Templates.defaults());
  }

  /**
   * The four templates, two per kind: the title's folder and the base name of its extracted files.
   */
  public record Templates(LayoutTemplate movieFolder, LayoutTemplate movieFile, LayoutTemplate episodeFolder, LayoutTemplate episodeFile) {

    public static final String MOVIE_FOLDER = "movies/{title}[ ({year})]";
    public static final String MOVIE_FILE = "{title}[ ({year})]";
    public static final String EPISODE_FOLDER = "shows/{show}/s{season:00}/e{episode:00}";
    public static final String EPISODE_FILE = "{show} - S{season:00}E{episode:00}";

    public Templates {
      require(movieFolder, MediaKind.MOVIE, false, "movieFolder");
      require(movieFile, MediaKind.MOVIE, true, "movieFile");
      require(episodeFolder, MediaKind.EPISODE, false, "episodeFolder");
      require(episodeFile, MediaKind.EPISODE, true, "episodeFile");
    }

    /** {@code movies/Title (Year)}, {@code shows/Show/s01/e03}: the original metopsis tree. */
    public static Templates defaults() {
      return of(MOVIE_FOLDER, MOVIE_FILE, EPISODE_FOLDER, EPISODE_FILE);
    }

    /** @throws TemplateException for the first template that does not parse */
    public static Templates of(String movieFolder, String movieFile, String episodeFolder, String episodeFile) {
      return new Templates(
          LayoutTemplate.folder(movieFolder, MediaKind.MOVIE),
          LayoutTemplate.fileName(movieFile, MediaKind.MOVIE),
          LayoutTemplate.folder(episodeFolder, MediaKind.EPISODE),
          LayoutTemplate.fileName(episodeFile, MediaKind.EPISODE));
    }

    /** These templates, with the folder and file templates of {@code folder}'s kind replaced. */
    public Templates with(LayoutTemplate folder, LayoutTemplate file) {
      require(folder, folder.kind(), false, "folder");
      require(file, folder.kind(), true, "file");
      return folder.kind() == MediaKind.MOVIE
          ? new Templates(folder, file, episodeFolder, episodeFile)
          : new Templates(movieFolder, movieFile, folder, file);
    }

    public LayoutTemplate folder(MediaKind kind) {
      return kind == MediaKind.MOVIE ? movieFolder : episodeFolder;
    }

    public LayoutTemplate file(MediaKind kind) {
      return kind == MediaKind.MOVIE ? movieFile : episodeFile;
    }

    private static void require(LayoutTemplate t, MediaKind kind, boolean fileName, String what) {
      Objects.requireNonNull(t, what);
      if (t.kind() != kind || t.isFileName() != fileName) {
        throw new IllegalArgumentException(what + " must be a " + kind.name().toLowerCase(java.util.Locale.ROOT)
            + (fileName ? " file name" : " folder") + " template");
      }
    }
  }

  public LibraryLayout withTemplates(Templates value) {
    return new LibraryLayout(root, packageFolder, value);
  }

  /**
   * Where {@code identity}'s outputs go.
   *
   * @throws TemplateException when a template needs a value the identity does not have
   */
  public Placement place(MediaIdentity identity) {
    String relative = templates.folder(identity.kind()).render(identity);
    Path folder = root.resolve(relative).normalize();
    if (!folder.startsWith(root)) {
      // templates and values cannot produce this; kept as a guard for the invariant
      throw new IllegalStateException(folder + " is outside the library " + root);
    }
    Path pkg = packageFolder.isEmpty() ? folder : folder.resolve(packageFolder);
    return new Placement(folder, relative, pkg, templates.file(identity.kind()).render(identity));
  }

  /**
   * @param folder the title's folder
   * @param relativeFolder the same, relative to the root, with {@code /} separators
   * @param packageFolder where its HLS package goes
   * @param fileName the base name of its extracted files ({@code Severance - S01E03}), to which a
   *     language and an extension are added
   */
  public record Placement(Path folder, String relativeFolder, Path packageFolder, String fileName) {
    public Placement {
      Objects.requireNonNull(folder);
      Objects.requireNonNull(relativeFolder);
      Objects.requireNonNull(packageFolder);
      Objects.requireNonNull(fileName);
    }
  }
}
