package com.metopsis.core.media.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RenditionNamesTest {

  @Test
  void foldersAreSafeAndUniqueIgnoringCase() {
    RenditionNames names = new RenditionNames();

    assertEquals("it", names.folder("it"));
    assertEquals("it-2", names.folder("it"));
    assertEquals("IT-3", names.folder("IT"), "Windows and macOS would merge it and IT");
    assertEquals("director_s_cut", names.folder(" director's cut "));
  }

  @Test
  void namesWindowsReservesGetASuffix() {
    RenditionNames names = new RenditionNames();

    assertEquals("con_", names.folder("con"));
    assertEquals("COM1_", names.folder("COM1"));
    assertEquals("console", names.folder("console"));
  }

  @Test
  void displayNamesAreUniqueAndQuotable() {
    RenditionNames names = new RenditionNames();

    assertEquals("Italian", names.display("Italian"));
    assertEquals("Italian 2", names.display("Italian"));
    assertEquals("The 'Cut'", names.display("The \"Cut\""));
  }

  @Test
  void eachInstanceIsOneSetOfSiblings() {
    assertEquals("en", new RenditionNames().folder("en"));
    assertEquals("en", new RenditionNames().folder("en"));
  }
}
