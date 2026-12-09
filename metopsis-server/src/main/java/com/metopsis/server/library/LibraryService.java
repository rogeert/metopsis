package com.metopsis.server.library;

import com.metopsis.server.api.view.FolderRequest;
import com.metopsis.server.api.view.LayoutTemplatesView;
import com.metopsis.server.api.view.LibraryView;
import com.metopsis.server.api.view.PlacementRequest;
import com.metopsis.server.api.view.PlacementView;
import com.metopsis.server.api.view.SourceEntryKind;
import com.metopsis.server.api.view.SourceEntryView;
import com.metopsis.server.api.view.SourceListingView;
import com.metopsis.server.api.view.SourceRootView;
import com.metopsis.server.api.view.SourceView;
import com.metopsis.server.api.view.TitleKind;
import com.metopsis.server.api.view.TitleView;
import com.metopsis.core.FFprobe;
import com.metopsis.core.probe.ProbeResult;
import com.metopsis.core.hls.PlaylistParser;
import com.metopsis.core.hls.Rendition;
import com.metopsis.server.library.LayoutTemplate;
import com.metopsis.server.library.LibraryLayout;
import com.metopsis.server.library.MediaIdentity;
import com.metopsis.server.library.MediaKind;
import com.metopsis.server.library.MediaRoots;
import com.metopsis.server.library.NameParser;
import com.metopsis.server.library.SourceAccessException;
import com.metopsis.server.library.TemplateException;
import com.metopsis.server.MetopsisServerProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sources and the library for the API: browsing the configured source roots, probing a file there,
 * and placing a title under the library root. Settings are checked when the server starts: a
 * missing source folder or a template typo stops it with the setting's name.
 */
@Service
public class LibraryService {

  private static final Logger LOG = LoggerFactory.getLogger(LibraryService.class);

  private final MediaRoots roots;
  private final LibraryLayout.Templates templates;
  private final String packageFolder;
  private final Optional<LibraryLayout> layout;
  private final FFprobe ffprobe;

  public LibraryService(MetopsisServerProperties properties, FFprobe ffprobe) {
    this.ffprobe = ffprobe;
    this.roots = new MediaRoots(properties.sources().stream().map(LibraryService::root).toList());
    MetopsisServerProperties.Library library = properties.library();
    this.templates = templates(library.templates());
    this.packageFolder = library.packageFolder() == null ? "" : library.packageFolder();
    try {
      this.layout = library.rootPath().map(root -> new LibraryLayout(root, packageFolder, templates));
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("metopsis.server.library: " + e.getMessage(), e);
    }
    layout.ifPresentOrElse(
        l -> LOG.info("Library at {} ({} source roots)", l.root(), roots.roots().size()),
        () -> LOG.info("No library root (metopsis.server.library.root): outputs are chosen by hand"));
  }

  private static MediaRoots.Root root(MetopsisServerProperties.Source source) {
    Path path = source.absolutePath();
    if (!Files.isDirectory(path)) {
      throw new IllegalStateException("metopsis.server.sources: '" + source.name() + "' is " + path + ", which is not a folder");
    }
    return new MediaRoots.Root(source.name(), path);
  }

  private static LibraryLayout.Templates templates(MetopsisServerProperties.Templates t) {
    String at = "metopsis.server.library.templates.";
    return new LibraryLayout.Templates(
        parse(() -> LayoutTemplate.folder(t.movieFolder(), MediaKind.MOVIE), at + "movie-folder"),
        parse(() -> LayoutTemplate.fileName(t.movieFile(), MediaKind.MOVIE), at + "movie-file"),
        parse(() -> LayoutTemplate.folder(t.episodeFolder(), MediaKind.EPISODE), at + "episode-folder"),
        parse(() -> LayoutTemplate.fileName(t.episodeFile(), MediaKind.EPISODE), at + "episode-file"));
  }

  private static LayoutTemplate parse(java.util.function.Supplier<LayoutTemplate> parse, String setting) {
    try {
      return parse.get();
    } catch (TemplateException e) {
      throw new IllegalStateException(setting + ": " + e.getMessage(), e);
    }
  }

  public LibraryView library() {
    return new LibraryView(
        layout.map(l -> l.root().toString()).orElse(null),
        packageFolder,
        new LayoutTemplatesView(
            templates.movieFolder().text(), templates.movieFile().text(), templates.episodeFolder().text(), templates.episodeFile().text()),
        roots.roots().stream().map(r -> new SourceRootView(r.name(), r.path().toString())).toList());
  }

  /** @throws com.metopsis.server.library.SourceAccessException for a path the roots do not allow */
  public SourceListingView list(String root, String path) {
    MediaRoots.Listing listing = roots.list(root, path);
    return new SourceListingView(
        listing.root().name(),
        listing.path(),
        listing.entries().stream()
            .map(e -> new SourceEntryView(e.name(), e.path(), SourceEntryKind.valueOf(e.kind().name()), e.size(), e.modified()))
            .toList(),
        listing.truncated());
  }

  /**
   * Probes a file of a root.
   *
   * @throws com.metopsis.server.library.SourceAccessException for a path the roots do not allow
   * @throws com.metopsis.core.probe.ProbeException when FFprobe cannot read it as media
   */
  public SourceView probe(String root, String path) throws InterruptedException {
    return probe(roots.resolve(root, path), path, roots.root(root).orElseThrow());
  }

  /**
   * Probes a file by its absolute path, when it is in one of the source roots: the builder reading
   * the tracks of a job's input.
   *
   * @throws SourceAccessException for a path in no root
   */
  public SourceView probeFile(String file) throws InterruptedException {
    MediaRoots.Located located = roots.locate(file);
    return probe(roots.resolve(located.root().name(), located.path()), located.path(), located.root());
  }

  private SourceView probe(Path file, String path, MediaRoots.Root r) throws InterruptedException {
    if (Files.isDirectory(file)) {
      throw new SourceAccessException(SourceAccessException.Reason.NOT_A_FOLDER, "'" + path + "' is a folder: pick a file in it");
    }
    if (MediaRoots.kindOf(file.getFileName().toString()) == MediaRoots.EntryKind.OTHER) {
      // a playlist or an ffconcat file would make FFprobe open files outside the root
      throw new SourceAccessException(SourceAccessException.Reason.NOT_MEDIA, "'" + path + "' is not a media file Metopsis inspects");
    }
    ProbeResult probe = ffprobe.probe(file);
    String relative = realRelative(r.path(), file);
    // the name is read from inside the root: its own folder ("inbox") is no show's name
    return SourceViews.source(r.name(), relative, file, probe, NameParser.identify(Path.of(relative)).map(SourceViews::title));
  }

  private static String realRelative(Path root, Path file) {
    try {
      return root.toRealPath().relativize(file).toString().replace('\\', '/');
    } catch (IOException e) {
      return file.getFileName().toString();
    }
  }

  /**
   * Where a title's outputs go, with the request's templates if it has any.
   *
   * @throws PlacementException naming the field at fault
   */
  public PlacementView place(PlacementRequest request) {
    LibraryLayout base =
        layout.orElseThrow(() -> new PlacementException(PlacementException.Field.LIBRARY, -1,
            "no library is configured: set metopsis.server.library.root, or choose the output folder by hand"));
    MediaIdentity identity = identity(request.title());
    MediaKind kind = identity.kind();
    LayoutTemplate folder = template(request.folderTemplate(), PlacementException.Field.FOLDER_TEMPLATE, () -> templates.folder(kind),
        t -> LayoutTemplate.folder(t, kind));
    LayoutTemplate file = template(request.fileTemplate(), PlacementException.Field.FILE_TEMPLATE, () -> templates.file(kind),
        t -> LayoutTemplate.fileName(t, kind));
    LibraryLayout.Placement placement;
    try {
      placement = base.withTemplates(templates.with(folder, file)).place(identity);
    } catch (TemplateException e) {
      PlacementException.Field field =
          e.template().equals(file.text()) && !e.template().equals(folder.text())
              ? PlacementException.Field.FILE_TEMPLATE
              : PlacementException.Field.FOLDER_TEMPLATE;
      throw new PlacementException(field, e.position(), e.problem());
    }
    return contents(placement.folder(), placement.relativeFolder(), placement.packageFolder(), placement.fileName());
  }

  /**
   * A title's folder chosen by hand: its package folder (the configured package folder inside it)
   * and what is there already.
   *
   * @throws PlacementException for a relative folder or a file name that is not one
   */
  public PlacementView inspect(FolderRequest request) {
    Path folder;
    try {
      folder = Path.of(request.folder().strip());
    } catch (InvalidPathException e) {
      throw new PlacementException(PlacementException.Field.FOLDER, -1, "not a path on this server: " + e.getReason());
    }
    if (!folder.isAbsolute()) {
      throw new PlacementException(PlacementException.Field.FOLDER, -1, "the folder must be absolute, a path on the server");
    }
    String name = request.fileName().strip();
    if (name.isEmpty() || name.contains("/") || name.contains("\\")) {
      throw new PlacementException(PlacementException.Field.FILE_NAME, -1, "a file name, without folders");
    }
    folder = folder.normalize();
    return contents(folder, "", packageFolder.isEmpty() ? folder : folder.resolve(packageFolder), name);
  }

  private static PlacementView contents(Path folder, String relative, Path pkg, String fileName) {
    Path master = pkg.resolve("master.m3u8");
    boolean exists = Files.isRegularFile(master);
    return new PlacementView(
        folder.toString(), relative, pkg.toString(), fileName, exists, exists ? trackFolders(master) : List.of(), filesNamedAfter(folder, fileName));
  }

  /**
   * Files in {@code folder} named {@code <fileName>.<anything>}: the extracted files of the title.
   * Only those, so the answer says nothing else about the folder.
   */
  private static List<String> filesNamedAfter(Path folder, String fileName) {
    if (!Files.isDirectory(folder)) {
      return List.of();
    }
    String prefix = (fileName + ".").toLowerCase(java.util.Locale.ROOT);
    try (var listing = Files.list(folder)) {
      return listing
          .filter(Files::isRegularFile)
          .map(p -> p.getFileName().toString())
          .filter(n -> n.toLowerCase(java.util.Locale.ROOT).startsWith(prefix))
          .sorted()
          .limit(500)
          .toList();
    } catch (IOException e) {
      LOG.debug("Cannot list {}", folder, e);
      return List.of();
    }
  }

  private static LayoutTemplate template(
      String text,
      PlacementException.Field field,
      java.util.function.Supplier<LayoutTemplate> fallback,
      java.util.function.Function<String, LayoutTemplate> parse) {
    if (text == null || text.isBlank()) {
      return fallback.get();
    }
    try {
      return parse.apply(text);
    } catch (TemplateException e) {
      throw new PlacementException(field, e.position(), e.problem());
    }
  }

  private static MediaIdentity identity(TitleView t) {
    try {
      return switch (t.kind()) {
        case MOVIE -> new MediaIdentity.Movie(require(t.title(), "title"), year(t.year()));
        case EPISODE ->
            new MediaIdentity.Episode(
                require(t.show(), "show"),
                year(t.year()),
                t.season() == null ? missing("season") : t.season(),
                t.episode() == null ? missing("episode") : t.episode(),
                Optional.ofNullable(t.title()));
      };
    } catch (IllegalArgumentException | NullPointerException e) {
      throw new PlacementException(PlacementException.Field.TITLE, -1, e.getMessage());
    }
  }

  private static String require(String value, String what) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(what + " is required");
    }
    return value;
  }

  private static int missing(String what) {
    throw new IllegalArgumentException(what + " is required");
  }

  private static OptionalInt year(Integer year) {
    return year == null ? OptionalInt.empty() : OptionalInt.of(year);
  }

  /** {@code audio/it}, {@code sub/en}: what a package already has, so new tracks can be named apart. */
  private static List<String> trackFolders(Path master) {
    try {
      return PlaylistParser.parseMaster(Files.readString(master, StandardCharsets.UTF_8)).renditions().stream()
          .map(Rendition::uri)
          .map(uri -> uri.contains("/") ? uri.substring(0, uri.lastIndexOf('/')) : uri)
          .distinct()
          .toList();
    } catch (IOException | IllegalArgumentException e) {
      // a master this server cannot read: the job file's compile reports it where it matters
      LOG.debug("Cannot list the tracks of {}", master, e);
      return List.of();
    }
  }

  static TitleKind kindOf(MediaKind kind) {
    return TitleKind.valueOf(kind.name());
  }
}
