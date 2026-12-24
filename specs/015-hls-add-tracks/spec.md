# Feature Specification: Adding Tracks to an HLS Package

**Feature**: `015-hls-add-tracks`

**Created**: 2026-12-24

**Status**: Asked for by the owner. Built.

**Input**: Owner: "add adding languages or subtitles".

A film is often online before all languages are ready. Making the package again would encode the picture again. Now sound and subtitles can be added to a finished package.

```java
MediaInfo italian = ffmpeg.probe(Path.of("italian.srt"));
ffmpeg.run(HlsPackage.of(italian, Path.of("holiday-stream"))
        .addToExisting()
        .language(italian.subtitleStreams().getFirst(), "it"));
```

## Rules

- All audio tracks and text subtitles of the input are added, unless `audioTracks` or `subtitleTracks` choose. Its video isn't used.
- `language` and `title` name a track, whatever its file says. They work for new packages too.
- FFmpeg writes into the folder `metopsis.added` inside the package. When everything is complete, the tracks move to their places, and then the new master playlist replaces the old one. Until then, the package stays as it is, also after a failure or a stop. If one of the last steps fails, those before it are undone. They only rename. If even that fails, because another program holds a folder, the message says which folders are in the wrong place, and nothing is deleted. The next run that adds tracks first puts back what such a failure or a killed program left in the wrong place, and then deletes the rest.
- If there is a track in the same folder, the run is refused. With `addOrReplace()` instead of `addToExisting()`, it is replaced and stays the default if it was. Players that play this very track may stumble at that moment.
- A folder of a picture size is never replaced.
- The segments must have the format of the package, or the run is refused.
- The default track stays the same. In a package without sound, the first new audio track becomes the default.
- Names that are taken get a number, such as `English (2)`.
- The master playlist keeps everything else, also what others wrote into it. `BANDWIDTH`, `AVERAGE-BANDWIDTH` and `CODECS` count the new sound.
- Two runs can't change a package at the same time. The second is refused.
- Only packages of Metopsis can be changed. Others don't say which folders belong to them.

Players that already have the master playlist see new tracks when they load it again.

## Decisions

| Question | Decision | Why |
| --- | --- | --- |
| A class of its own, or a method of `HlsPackage`? | A method. | Folders, bit rate, channels and the choice of tracks are the same, and jobs can run it already. |
| Take the segment length and folders from the package? | No. | It doesn't say them for certain. Callers who changed them set them again. |
| `overwrite()` for single tracks? | No, `addOrReplace()`. | `overwrite()` deletes the whole package, and one word must not mean both. |
| Remove tracks? | Not now. | Not asked for. |
