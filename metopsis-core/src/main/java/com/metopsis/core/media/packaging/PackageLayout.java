package com.metopsis.core.media.packaging;

import com.metopsis.core.media.ladder.VideoRendition;
import java.nio.file.Path;

/**
 * Where everything of a package goes, identical for both strategies:
 *
 * <pre>
 * out/master.m3u8
 * out/video/1080p/playlist.m3u8, init.mp4, segment_00000.m4s ...   (one per ladder rung)
 * out/audio/it/playlist.m3u8, init.mp4, segment_00000.m4s ...      (one per audio track, ISO 639-1)
 * out/sub/it/playlist.m3u8, it.vtt                                 (forced tracks: sub/it-forced)
 * </pre>
 *
 * <p>With MPEG-TS segments there is no {@code init.mp4} and segments are {@code segment_00000.ts}.
 * A rendition's path, with {@code /}, is also its URI in the master playlist.
 */
final class PackageLayout {

  static final String MEDIA_PLAYLIST = "playlist.m3u8";
  static final String INIT_SEGMENT = "init.mp4";
  static final String SEGMENT_PATTERN = "segment_%05d.";
  static final String AUDIO_GROUP = "audio";
  static final String SUBTITLE_GROUP = "subs";
  /** Where FFmpeg writes an encrypted package's rendition in the clear ({@link SegmentEncryptor}). */
  static final String CLEAR_FOLDER = ".clear";

  private final Path root;

  PackageLayout(Path root) {
    this.root = root;
  }

  Path master() {
    return root.resolve(HlsPlan.MASTER_PLAYLIST);
  }

  Path dir(VideoRendition v) {
    return root.resolve(path(v));
  }

  Path dir(AudioRendition a) {
    return root.resolve(path(a));
  }

  Path dir(SubtitleRendition s) {
    return root.resolve(path(s));
  }

  static String path(VideoRendition v) {
    return "video/" + v.name();
  }

  static String path(AudioRendition a) {
    return "audio/" + a.name();
  }

  static String path(SubtitleRendition s) {
    return "sub/" + s.name();
  }

  /** The media playlist of a rendition, relative to the master: its URI there. */
  static String uri(String renditionPath) {
    return renditionPath + "/" + MEDIA_PLAYLIST;
  }

  /** The WebVTT file of a subtitle rendition: {@code sub/it/it.vtt}, named after its folder. */
  static String vttName(String renditionName) {
    return renditionName + ".vtt";
  }
}
