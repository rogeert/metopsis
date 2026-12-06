package com.metopsis.core.command;

import java.io.File;
import java.nio.file.Path;

/**
 * Renders local paths the way FFmpeg wants them on the command line.
 *
 * <p>Paths are made absolute (FFmpeg's working directory is not the caller's concern) and use
 * {@code /} as separator on every OS. Windows builds of FFmpeg accept forward slashes everywhere,
 * while some muxers only understand them: the HLS muxer finds the playlist directory with {@code
 * strrchr(path, '/')}, so with backslashes it writes fMP4 init segments into the process working
 * directory instead of next to the playlist (verified with FFmpeg 8.0 on Windows).
 */
public final class FilePaths {

  private FilePaths() {}

  /** The absolute, normalized path with {@code /} separators, ready to be an FFmpeg argument. */
  public static String argument(Path path) {
    String absolute = path.toAbsolutePath().normalize().toString();
    return File.separatorChar == '/' ? absolute : absolute.replace(File.separatorChar, '/');
  }
}
