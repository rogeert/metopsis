---
sidebar_position: 6
title: HLS playlists
---

# HLS playlists

`com.metopsis.core.hls` models master and media playlists. The packager uses it, but you can use it on its
own as well: in a key server, a URL rewriter, or a tool that inspects packages.

```java
MasterPlaylist master = PlaylistParser.parseMaster(Files.readString(pkg.resolve("master.m3u8")));
for (VariantStream variant : master.variants()) {
  System.out.println(variant.uri() + " " + variant.bandwidth() + " " + variant.codecs());
}
master.renditions();    // EXT-X-MEDIA: audio and subtitle tracks
master.sessionKeys();   // EXT-X-SESSION-KEY, for an encrypted package

String text = PlaylistWriter.write(master);
Duration length = PlaylistParser.mediaDuration(Files.readString(pkg.resolve("video/720p/playlist.m3u8")));
```

- **The parser is strict.** A tag or attribute it does not model is refused with its line number, never
  dropped. A playlist that goes through the model therefore never loses information without you knowing.
- **The records validate themselves.** For example, a `MasterPlaylist` needs at least one variant, and
  every group a variant references must exist.
- **Masters are updated in place.** `addTracks` packages merge their renditions with
  `MasterPlaylistFiles.update`. It reads the master, applies `MasterUpdate`s, and writes the result beside
  the old file before moving it over atomically. All of this happens under an in-JVM lock and an OS file
  lock (`.master.m3u8.lock`).
