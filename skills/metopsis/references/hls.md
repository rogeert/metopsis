# HLS

`HlsPackage` encodes a video in several sizes and writes all segments and playlists into one folder.

```java
FFmpeg ffmpeg = FFmpeg.find();
MediaInfo info = ffmpeg.probe(Path.of("input.mp4"));

HlsPackage hls = HlsPackage.of(info, Path.of("stream"));
ffmpeg.run(hls);          // or engine.submit("HLS", hls)

hls.masterPlaylist();     // stream/master.m3u8
```

```text
stream
├── master.m3u8
├── video/1080p, 720p, 480p, 360p
├── audio/en
└── subtitles/en
```

The master playlist is written last: if it exists, the package can be played. A run that was stopped leaves a shorter package, so check the result or the job state too. Serve the folder with any web server.

## Settings

```java
HlsPackage custom = HlsPackage.of(info, Path.of("custom"))
        .sizes(HlsSize.P1080, HlsSize.P720)
        .segmentLength(Duration.ofSeconds(4))
        .segmentFormat(HlsSegmentFormat.MPEG_TS)
        .preset(Preset.FAST)
        .maxAudioChannels(HlsAudioChannels.SURROUND_5_1)
        .audioKbps(384);
```

| Setting | Default |
| --- | --- |
| `sizes` | 1080p, 720p, 480p and 360p; the video is never enlarged. `P2160` to `P240` |
| `segmentLength` | 6 seconds; 1 to 60 |
| `segmentFormat` | `FMP4`, the only one for H.265 and AV1 |
| `videoCodec` | `H264`; also `H265` and `AV1`, which are smaller, but don't play everywhere. AV1 is slow and ignores `preset` |
| `videoEncoder` | The processor; takes the result of `graphicsCardOrProcessor(codec)` instead of `videoCodec` |
| `copyVideo` | Off, see below |
| `maxAudioChannels`, `audioKbps` | Stereo with 128 kbit/s; surround gets 384 kbit/s |
| `audioTracks`, `subtitleTracks` | All tracks of the input |
| `videoFolders`, `audioFolders`, `subtitleFolders` | `"video/{quality}"`, `"audio/{language}"`, `"subtitles/{language}"`; audio and subtitles also know `{number}` |

Video is always 8-bit and audio is AAC. HDR is converted to SDR.

`copyVideo()` copies the video instead of encoding it: one size, very fast. It throws an `IllegalArgumentException` if the film can't be copied: only 8-bit H.264, H.265 and AV1 can, without HDR, rotation or interlacing. Segments start at the key frames of the film, so they can be longer than `segmentLength`. To encode the others:

```java
HlsPackage quick;
try {
    quick = HlsPackage.of(info, Path.of("quick")).copyVideo();
} catch (IllegalArgumentException e) {
    quick = HlsPackage.of(info, Path.of("quick"));
}
```

## Tracks and languages

The player's default audio track is the one that the input marks, or else the first. With `audioTracks`, it is the first of the list. Languages and titles come from the input and can be set:

```java
AudioStream track = info.audioStreams().getFirst();

HlsPackage oneTrack = HlsPackage.of(info, Path.of("one-track"))
        .audioTracks(List.of(track))
        .language(track, "en")
        .title(track, "English")
        .subtitleTracks(List.of());
```

- `withoutVideo()` makes a package with audio only.
- Subtitles made of pictures (DVD, Blu-ray) don't work in HLS, and the run fails. `withoutUnsupportedSubtitles()` leaves them out.

## Adding a language later

`addToExisting()` adds audio or subtitles without encoding the video again. Probe the new file, and use the folder of the package:

```java
MediaInfo italian = ffmpeg.probe(Path.of("italian.srt"));

ffmpeg.run(HlsPackage.of(italian, Path.of("stream"))
        .addToExisting()
        .language(italian.subtitleStreams().getFirst(), "it"));
```

It fails if that language is already there; `addToExistingOrReplace()` replaces it. New audio needs the `segmentFormat` of the package and, if the package is encrypted, `encryptedWith` too. The video itself can't be added or changed this way: use `overwrite()` for a new package.

## Encryption

AES-128 for video and audio segments; subtitles stay readable. This isn't DRM: whoever gets the key can decrypt.

```java
HlsKey key = HlsKey.random("https://example.com/keys/42");   // where players get the key

ffmpeg.run(HlsPackage.of(info, Path.of("encrypted")).encryptedWith(key));

key.bytes();                                                  // the 16 bytes to return at that address
```

- Metopsis doesn't save the key. Store it before the run, outside the folder that is published. `HlsKey.of(bytes, address)` makes it again.
- Return the key only to users who may watch, over HTTPS, as the 16 raw bytes: no JSON, no Base64. Never log it.
- Use a new key for each video.
- Playback in Safari hasn't been tested; `HlsSegmentFormat.MPEG_TS` is the safer format there.
- Publish the folder only after the run has ended, because segments are encrypted at the end. If the run is stopped then, the encryption gets 10 seconds; after that the package is deleted, and the run is `ABORTED`.
- When adding audio to a published package, block the folder `metopsis.added` on the web server until the run has ended.

## Existing packages

The run fails if the folder isn't empty. `overwrite()` replaces an earlier package, and fails if anything else is in the folder, such as the input file. Use a folder of its own for each video; the folder around it must exist.

## Seek-bar previews

`SeekBarPreviews` makes sheets of small pictures and a WebVTT file that tells players which picture belongs to which time (`sheet.jpg#xywh=...`). It runs like a package, also as a job:

```java
SeekBarPreviews previews = SeekBarPreviews.of(info, Path.of("previews"));
ffmpeg.run(previews);

previews.webVtt();        // previews/previews.vtt, written last; give its address to the player
```

- Use a folder of its own next to the HLS package, not inside it. Serve the whole folder.
- `interval(Duration)` from 1 to 60 seconds and `maxWidth(int)` from 16 to 320 change the defaults: about 100 pictures, 160 pixels wide.
- Only key frames are read. `exact()` reads every picture and takes much longer.
