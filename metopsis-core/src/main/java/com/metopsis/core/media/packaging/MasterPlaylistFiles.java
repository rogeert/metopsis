package com.metopsis.core.media.packaging;

import com.metopsis.core.hls.MasterPlaylist;
import com.metopsis.core.hls.MasterUpdate;
import com.metopsis.core.hls.MediaPlaylist;
import com.metopsis.core.hls.PlaylistParseException;
import com.metopsis.core.hls.PlaylistParser;
import com.metopsis.core.hls.PlaylistWriter;
import com.metopsis.core.hls.Rendition;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Reads, changes and writes a package's {@code master.m3u8}: merges for {@link
 * PackagingStep.UpdateMaster}, and the master an {@code hls} job writes ({@link #replace}).
 *
 * <p>Two jobs adding a language each to the same package must not lose one of them, and a package
 * written again while a track is merged into it must not lose its new ladder, so every write of a
 * master runs under one lock: a lock per folder inside this JVM (keyed by its real path, so two
 * spellings of one folder share it), and an OS file lock on {@code .master.m3u8.lock} next to the
 * master for other processes on the machine (workers sharing a store on one host). The lock file
 * stays: deleting it would race with the next locker. The new master replaces the old one by an
 * atomic rename, so players never read half a playlist.
 */
public final class MasterPlaylistFiles {

  private static final ConcurrentHashMap<Path, ReentrantLock> LOCKS = new ConcurrentHashMap<>();

  private MasterPlaylistFiles() {}

  /**
   * Applies updates to the master at {@code path}.
   *
   * @return the master as written
   * @throws PackagingException with {@code step} when the master is missing, cannot be read back
   *     into the model, or cannot be written
   */
  public static MasterPlaylist update(String step, Path path, List<MasterUpdate> updates) {
    Path master = path.toAbsolutePath().normalize();
    return locked(step, master, () -> merge(step, master, updates));
  }

  /**
   * Writes a whole master (the one a package's plan made), under the same lock as {@link #update}:
   * a merge running at that moment is either before it or after it, never interleaved.
   */
  public static void replace(String step, Path path, String content) {
    Path master = path.toAbsolutePath().normalize();
    try {
      Files.createDirectories(master.getParent());
    } catch (IOException e) {
      throw new PackagingException(step, "cannot create " + master.getParent(), e);
    }
    locked(step, master, () -> {
      write(master, content);
      return null;
    });
  }

  private interface LockedAction<T> {
    T run() throws IOException;
  }

  private static <T> T locked(String step, Path master, LockedAction<T> action) {
    Path folder;
    try {
      folder = master.getParent().toRealPath();
    } catch (NoSuchFileException e) {
      throw new PackagingException(step, "no HLS package at " + master.getParent() + " (the folder does not exist)", e);
    } catch (IOException e) {
      throw new PackagingException(step, "cannot open the package folder " + master.getParent(), e);
    }
    // one entry per package folder ever written by this JVM: small, and a lock must not be dropped while in use
    ReentrantLock lock = LOCKS.computeIfAbsent(folder.resolve(master.getFileName()), p -> new ReentrantLock());
    lock.lock();
    try (FileChannel channel =
            FileChannel.open(master.resolveSibling("." + master.getFileName() + ".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
      // released when the channel closes
      channel.lock();
      return action.run();
    } catch (OverlappingFileLockException e) {
      // only another lock of this JVM on the same file, through a path the real-path key did not unify
      throw new PackagingException(step, master + " is being written by another job of this server; retry", e);
    } catch (NoSuchFileException e) {
      throw new PackagingException(step, "no HLS package at " + master.getParent() + " (the folder does not exist)", e);
    } catch (IOException e) {
      throw new PackagingException(step, "cannot write " + master, e);
    } finally {
      lock.unlock();
    }
  }

  private static MasterPlaylist merge(String step, Path master, List<MasterUpdate> updates) throws IOException {
    String text;
    try {
      text = Files.readString(master, StandardCharsets.UTF_8);
    } catch (NoSuchFileException e) {
      throw new PackagingException(
          step, "no HLS package at " + master.getParent() + ": " + master.getFileName() + " is missing (package the video first)", e);
    }
    MasterPlaylist playlist;
    try {
      playlist = PlaylistParser.parseMaster(text);
    } catch (PlaylistParseException e) {
      throw new PackagingException(step, master + " cannot be extended: " + e.getMessage(), e);
    }
    try {
      for (MasterUpdate update : updates) {
        playlist = update.applyTo(playlist);
      }
    } catch (IllegalArgumentException e) {
      throw new PackagingException(step, master + " cannot be extended: " + e.getMessage(), e);
    }
    writeSubtitlePlaylists(step, master, playlist, updates);
    write(master, PlaylistWriter.write(playlist));
    return playlist;
  }

  /**
   * An added subtitle track is one WebVTT file, and its playlist's single segment must last as long
   * as the package, which its source cannot say (an {@code .srt} has no duration, and may come from
   * another release). The package's duration is that of its first variant's media playlist.
   */
  private static void writeSubtitlePlaylists(String step, Path master, MasterPlaylist playlist, List<MasterUpdate> updates)
      throws IOException {
    List<Rendition> subtitles =
        updates.stream().map(MasterUpdate::rendition).filter(r -> r.type() == Rendition.Type.SUBTITLES).toList();
    if (subtitles.isEmpty()) {
      return;
    }
    Path variant = master.resolveSibling(playlist.variants().getFirst().uri()).normalize();
    Duration duration;
    try {
      duration = PlaylistParser.mediaDuration(Files.readString(variant, StandardCharsets.UTF_8));
    } catch (NoSuchFileException e) {
      throw new PackagingException(step, "the package's playlist " + variant + " is missing", e);
    } catch (PlaylistParseException e) {
      throw new PackagingException(step, variant + " gives no duration for the subtitles: " + e.getMessage(), e);
    }
    for (Rendition r : subtitles) {
      Path media = master.resolveSibling(r.uri()).normalize();
      String vtt = PackageLayout.vttName(media.getParent().getFileName().toString());
      write(media, PlaylistWriter.write(MediaPlaylist.singleSegment(vtt, duration)));
    }
  }

  /** Write to a temporary sibling, then rename: readers never see a half-written playlist. */
  static void write(Path target, String content) throws IOException {
    Files.createDirectories(target.getParent());
    Path temp = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
    try {
      Files.writeString(temp, content, StandardCharsets.UTF_8);
      try {
        Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temp);
    }
  }
}
