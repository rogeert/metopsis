package com.metopsis.server.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MediaRootsTest {

  @TempDir Path dir;

  private MediaRoots roots() throws IOException {
    Path inbox = Files.createDirectories(dir.resolve("inbox"));
    Files.createDirectories(inbox.resolve("Shows/Severance"));
    Files.writeString(inbox.resolve("Shows/Severance/S01E01.mkv"), "x");
    Files.writeString(inbox.resolve("movie.MKV"), "xyz");
    Files.writeString(inbox.resolve("movie.it.srt"), "1");
    Files.writeString(inbox.resolve("notes.txt"), "");
    Files.writeString(inbox.resolve(".hidden.mkv"), "");
    Files.createDirectories(dir.resolve("secret"));
    Files.writeString(dir.resolve("secret/keys.txt"), "");
    return new MediaRoots(List.of(new MediaRoots.Root("inbox", inbox)));
  }

  @Test
  void listsFoldersFirstAndTellsMediaFromOtherFiles() throws IOException {
    MediaRoots.Listing listing = roots().list("inbox", "");
    assertEquals(
        List.of("Shows:DIRECTORY", "movie.it.srt:SUBTITLE", "movie.MKV:VIDEO", "notes.txt:OTHER"),
        listing.entries().stream().map(e -> e.name() + ":" + e.kind()).toList());
    assertEquals(3, listing.entries().get(2).size());
    assertEquals("Shows/Severance/S01E01.mkv", roots().list("INBOX", "Shows/Severance").entries().getFirst().path(), "root names ignore case");
    assertEquals("Shows/Severance", roots().list("inbox", "/Shows\\Severance/").path());
    assertFalse(roots().list("inbox", "").truncated());
  }

  @Test
  void pathsCannotLeaveTheRoot() throws IOException {
    MediaRoots roots = roots();
    assertEquals(SourceAccessException.Reason.OUTSIDE_ROOT, assertThrows(SourceAccessException.class, () -> roots.resolve("inbox", "../secret/keys.txt")).reason());
    assertEquals(SourceAccessException.Reason.OUTSIDE_ROOT, assertThrows(SourceAccessException.class, () -> roots.list("inbox", "Shows/../../secret")).reason());
    assertEquals(SourceAccessException.Reason.NOT_FOUND, assertThrows(SourceAccessException.class, () -> roots.resolve("inbox", "nope.mkv")).reason());
    assertEquals(SourceAccessException.Reason.NOT_FOUND, assertThrows(SourceAccessException.class, () -> roots.list("other", "")).reason());
    assertEquals(SourceAccessException.Reason.NOT_A_FOLDER, assertThrows(SourceAccessException.class, () -> roots.list("inbox", "movie.MKV")).reason());
    assertEquals(dir.resolve("inbox/movie.MKV").toRealPath(), roots.resolve("inbox", "movie.MKV"));
    // a character no file system takes: a refusal, not an unchecked InvalidPathException (a 500)
    assertEquals(SourceAccessException.Reason.NOT_FOUND, assertThrows(SourceAccessException.class, () -> roots.resolve("inbox", "bad\u0000name.mkv")).reason());
  }

  @Test
  void locatesAnAbsolutePathInItsRoot() throws IOException {
    MediaRoots roots = roots();
    MediaRoots.Located located = roots.locate(dir.resolve("inbox/Shows/Severance/S01E01.mkv").toString());
    assertEquals("inbox", located.root().name());
    assertEquals("Shows/Severance/S01E01.mkv", located.path());
    assertEquals(SourceAccessException.Reason.OUTSIDE_ROOT, assertThrows(SourceAccessException.class, () -> roots.locate(dir.resolve("secret/keys.txt").toString())).reason());
    assertEquals(SourceAccessException.Reason.OUTSIDE_ROOT, assertThrows(SourceAccessException.class, () -> roots.locate("inbox/movie.MKV")).reason(), "relative");
    assertEquals(SourceAccessException.Reason.NOT_FOUND, assertThrows(SourceAccessException.class, () -> roots.locate(dir.resolve("inbox/nope.mkv").toString())).reason());
  }

  @Test
  void aLinkLeadingOutOfTheRootIsNeitherListedNorOpened() throws IOException {
    MediaRoots roots = roots();
    Path link = dir.resolve("inbox/escape");
    try {
      Files.createSymbolicLink(link, dir.resolve("secret"));
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "symbolic links need a privilege on Windows: " + e.getMessage());
    }
    assertFalse(roots.list("inbox", "").entries().stream().anyMatch(e -> e.name().equals("escape")));
    assertEquals(SourceAccessException.Reason.OUTSIDE_ROOT, assertThrows(SourceAccessException.class, () -> roots.resolve("inbox", "escape/keys.txt")).reason());
  }

  @Test
  void rootsAreNamedOnce() {
    Path p = dir.toAbsolutePath();
    assertThrows(IllegalArgumentException.class, () -> new MediaRoots(List.of(new MediaRoots.Root("a", p), new MediaRoots.Root("A", p))));
    assertThrows(IllegalArgumentException.class, () -> new MediaRoots.Root("my media", p));
  }
}
