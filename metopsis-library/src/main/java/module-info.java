/**
 * Movies and TV shows on top of the job engine's plain paths: what a source file is ({@code
 * MediaIdentity}, guessed by {@code NameParser}), where its outputs go ({@code LibraryLayout} and
 * its {@code LayoutTemplate}s), and the folders sources may be picked from ({@code MediaRoots}).
 * Application concerns, kept out of core and media on purpose.
 */
module com.metopsis.library {
  requires transitive com.metopsis.core;

  exports com.metopsis.library;
}
