package com.metopsis.core.media.packaging;

import java.util.ArrayList;
import java.util.List;

/** What happens to {@code master.m3u8} in the output directory. */
public enum MasterMode {
  /** Write it from the plan: a new package. */
  WRITE {
    @Override
    PackagingStep masterStep(MasterComposer composer, PackageLayout layout, Renditions renditions, List<String> after) {
      return new PackagingStep.WriteMaster(
          "master", "Write " + HlsPlan.MASTER_PLAYLIST, layout.master(),
          composer.playlist(renditions.video(), renditions.audio(), renditions.subtitles()), after);
    }

    @Override
    boolean takesDefaultsFromSource() {
      return true;
    }

    @Override
    boolean writesSubtitlePlaylists() {
      return true;
    }
  },
  /**
   * Add the planned audio or subtitle renditions to the existing one, replacing those with the same
   * folder: a package gains a language without being re-encoded. The master must exist when the
   * step runs.
   */
  MERGE {
    @Override
    PackagingStep masterStep(MasterComposer composer, PackageLayout layout, Renditions renditions, List<String> after) {
      List<String> added = new ArrayList<>();
      renditions.audio().forEach(a -> added.add(PackageLayout.path(a)));
      renditions.subtitles().forEach(s -> added.add(PackageLayout.path(s)));
      return new PackagingStep.UpdateMaster(
          "master", "Add " + String.join(", ", added) + " to " + HlsPlan.MASTER_PLAYLIST, layout.master(),
          composer.updates(renditions.audio(), renditions.subtitles()), after);
    }

    /** A merged track is the default only when asked (or when its group has none: {@code MasterUpdate}). */
    @Override
    boolean takesDefaultsFromSource() {
      return false;
    }

    /** The subtitle playlists are written with the merge, timed to the package. */
    @Override
    boolean writesSubtitlePlaylists() {
      return false;
    }
  };

  /** The step that writes or updates the master, after the steps {@code after}. */
  abstract PackagingStep masterStep(MasterComposer composer, PackageLayout layout, Renditions renditions, List<String> after);

  /** Whether the source's default audio track becomes the package's default. */
  abstract boolean takesDefaultsFromSource();

  /** Whether the plan writes each subtitle's media playlist (which needs the source's duration). */
  abstract boolean writesSubtitlePlaylists();
}
