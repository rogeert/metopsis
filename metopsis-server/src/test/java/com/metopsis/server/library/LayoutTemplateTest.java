package com.metopsis.server.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LayoutTemplateTest {

  static final MediaIdentity.Movie DUNE = new MediaIdentity.Movie("Dune", OptionalInt.of(2021));
  static final MediaIdentity.Movie NO_YEAR = new MediaIdentity.Movie("Star Wars: A New Hope", OptionalInt.empty());
  static final MediaIdentity.Episode SEVERANCE =
      new MediaIdentity.Episode("Severance", OptionalInt.empty(), 1, 3, Optional.of("In Perpetuity"));

  @Test
  void rendersFieldsPaddingAndOptionalSections() {
    assertEquals("movies/Dune (2021)", LayoutTemplate.folder("movies/{title}[ ({year})]", MediaKind.MOVIE).render(DUNE));
    assertEquals(
        "movies/Star Wars - A New Hope", LayoutTemplate.folder("movies/{title}[ ({year})]", MediaKind.MOVIE).render(NO_YEAR),
        "the section is left out without a year, and ':' becomes ' -'");
    assertEquals(
        "shows/Severance/Season 01/Severance - S01E003 - In Perpetuity",
        LayoutTemplate.folder("shows/{show}/Season {season:00}/{show} - S{season:00}E{episode:000}[ - {title}]", MediaKind.EPISODE)
            .render(SEVERANCE));
    assertEquals("s1/e3", LayoutTemplate.folder("s{season}/e{episode}", MediaKind.EPISODE).render(SEVERANCE));
  }

  @Test
  void valuesCannotAddFoldersOrCharactersWindowsRefuses() {
    MediaIdentity.Movie tricky = new MediaIdentity.Movie("AC/DC: Live? <1991> ..", OptionalInt.empty());
    assertEquals("movies/AC-DC - Live 1991", LayoutTemplate.folder("movies/{title}", MediaKind.MOVIE).render(tricky));
    assertEquals("con_", LayoutTemplate.fileName("{title}", MediaKind.MOVIE).render(new MediaIdentity.Movie("con", OptionalInt.empty())));
  }

  @Test
  void anUnknownRequiredValueSaysHowToLeaveItOut() {
    TemplateException e =
        assertThrows(TemplateException.class, () -> LayoutTemplate.folder("movies/{title} ({year})", MediaKind.MOVIE).render(NO_YEAR));
    assertEquals("{year} is unknown for this movie: fill it in, or put it in [ ] to leave it out when unknown", e.problem());
    assertEquals(-1, e.position());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      quoteCharacter = '"',
      value = {
        "movies/{name}; 8; {name} is not a movie field (known: {title}, {year})",
        "movies/{season}; 8; {season} is not a movie field (known: {title}, {year})",
        "movies/{title:00}; 8; {title} is text: only numbers take :00",
        "movies/{title; 8; { is not closed",
        "movies/[{title}; 8; [ is not closed",
        "movies/[ (x)]{title}; 8; [ ] holds no field, so it is never left out",
        "movies/[[{year}]]; 9; [ ] cannot be nested",
        "/movies/{title}; 1; must be relative to the library root",
        "C:/movies/{title}; 1; must be relative to the library root",
        "movies/../{title}; 8; '..' would leave the folder",
        "movies//{title}; 7; has an empty folder name",
        "movies/{title}?; 15; '?' is not allowed in a file name on every OS",
      })
  void mistakesAreFoundWhenParsedWithTheirPosition(String template, int column, String problem) {
    TemplateException e = assertThrows(TemplateException.class, () -> LayoutTemplate.folder(template, MediaKind.MOVIE));
    assertEquals(problem, e.problem());
    assertEquals(column, e.position() + 1);
  }

  @Test
  void aFileNameHasNoFolders() {
    assertThrows(TemplateException.class, () -> LayoutTemplate.fileName("{show}/{season}", MediaKind.EPISODE));
  }

  @Test
  void theLayoutPlacesTheFolderThePackageAndTheFileName() {
    LibraryLayout layout = LibraryLayout.at(Path.of("/media/library").toAbsolutePath());
    LibraryLayout.Placement p = layout.place(SEVERANCE);
    assertEquals(layout.root().resolve("shows/Severance/s01/e03"), p.folder());
    assertEquals("shows/Severance/s01/e03", p.relativeFolder());
    assertEquals(p.folder().resolve("hls"), p.packageFolder());
    assertEquals("Severance - S01E03", p.fileName());

    LibraryLayout flat = new LibraryLayout(layout.root(), "", layout.templates());
    assertEquals(flat.place(DUNE).folder(), flat.place(DUNE).packageFolder(), "no package folder: the package is the title's folder");
    assertEquals("Dune (2021)", flat.place(DUNE).fileName());

    LibraryLayout custom =
        layout.withTemplates(layout.templates().with(
            LayoutTemplate.folder("TV/{show}/Season {season}", MediaKind.EPISODE), LayoutTemplate.fileName("{show} {season}x{episode:00}", MediaKind.EPISODE)));
    assertEquals("TV/Severance/Season 1", custom.place(SEVERANCE).relativeFolder());
    assertEquals("Severance 1x03", custom.place(SEVERANCE).fileName());
    assertEquals("movies/Dune (2021)", custom.place(DUNE).relativeFolder(), "the other kind keeps its templates");

    assertThrows(IllegalArgumentException.class, () -> new LibraryLayout(layout.root(), "../out", layout.templates()));
    assertThrows(IllegalArgumentException.class, () -> new LibraryLayout(Path.of("relative"), "hls", layout.templates()));
  }
}
