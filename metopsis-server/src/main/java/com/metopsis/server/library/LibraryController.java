package com.metopsis.server.library;

import com.metopsis.server.api.view.FolderRequest;
import com.metopsis.server.api.view.LibraryView;
import com.metopsis.server.api.view.PlacementRequest;
import com.metopsis.server.api.view.PlacementView;
import com.metopsis.server.api.view.SourceListingView;
import com.metopsis.server.api.view.SourceView;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Source roots, their folders and files, and where titles go in the library. Paths are relative to
 * a root and never leave it; nothing here writes.
 */
@RestController
@RequestMapping(path = "/api", produces = MediaType.APPLICATION_JSON_VALUE)
public class LibraryController {

  private final LibraryService library;

  public LibraryController(LibraryService library) {
    this.library = library;
  }

  /** The library's settings and the source roots. */
  @GetMapping("/library")
  public LibraryView library() {
    return library.library();
  }

  /**
   * Where a title's outputs go. Read-only, but a POST: the request carries a title and templates.
   */
  @PostMapping(path = "/library:place", consumes = MediaType.APPLICATION_JSON_VALUE)
  public PlacementView place(@RequestBody PlacementRequest request) {
    return library.place(request);
  }

  /** A title's folder chosen by hand: where its package goes, and what is there already. Read-only. */
  @PostMapping(path = "/library:inspect", consumes = MediaType.APPLICATION_JSON_VALUE)
  public PlacementView inspect(@RequestBody FolderRequest request) {
    return library.inspect(request);
  }

  /** @param path a folder relative to the root; empty for the root */
  @GetMapping("/sources/{root}/entries")
  public SourceListingView entries(@PathVariable String root, @RequestParam(defaultValue = "") String path) {
    return library.list(root, path);
  }

  /**
   * Probes a file by its absolute path on the server (a job's input), when it is inside one of the
   * source folders; anything else is refused.
   */
  @GetMapping("/sources:probe")
  public SourceView probeFile(@RequestParam String file) throws InterruptedException {
    return library.probeFile(file);
  }

  /** Probes a file: its streams, and what it probably is. */
  @GetMapping("/sources/{root}/probe")
  public SourceView probe(@PathVariable String root, @RequestParam String path) throws InterruptedException {
    return library.probe(root, path);
  }
}
