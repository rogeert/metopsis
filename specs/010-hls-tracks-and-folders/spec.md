# Feature Specification: Tracks and Folders of HLS Packages

**Feature**: `010-hls-tracks-and-folders`

**Created**: 2026-12-24

**Status**: Asked for by the owner. Built.

**Input**: Owner: "If I am on HLS, I want to be able to choose what to keep in the HLS. It could be video, some audio sources and maybe 2 out of 3 subtitles. I want to be able to set the folder structure. The default should be master.m3u8 then folders video, audio, subtitles and each has a folder for language/quality".

This adds to [spec 004](../004-hls/spec.md).

## How it looks

```java
MediaInfo film = ffmpeg.probe(Path.of("holiday.mkv"));

HlsPackage hls = HlsPackage.of(film, Path.of("holiday-stream"))
        .audioTracks(List.of(film.audioStreams().get(2), film.audioStreams().get(0)))
        .subtitleTracks(List.of())
        .videoFolders("picture/{quality}")
        .audioFolders("{language}/sound");
```

```text
holiday-stream/
  master.m3u8
  picture/1080p/  picture/720p/  picture/480p/  picture/360p/
  en/sound/  de/sound/
```

Without these calls, everything is kept, in `video/{quality}`, `audio/{language}` and `subtitles/{language}`.

## Rules

**What is kept**

- `audioTracks` and `subtitleTracks` take tracks of the film that the package was made with, in the order in which players list them. An empty list means none. A foreign or repeated track is refused at once.
- The first chosen audio track is the default. Without a choice it is the one that the film marks, or else the first.
- `withoutVideo()` makes a package with sound only. A film without a picture needs it too. At least video or sound must be left.
- Subtitles that can't become WebVTT are refused only if they were chosen, or if nothing was chosen.

**Folders**

- A pattern has names separated by `/`. Names can have the letters a to z, digits, `-` and `.`. All together have at most 100 characters, and names that Windows reserves are refused.
- `{quality}` is needed for the video, such as `720p`. `{language}` and `{number}` are for sound and subtitles, and optional. `HlsFolderPart` has them for forms.
- A track without a language gets `und`. `{language}` is the short code, such as `en`.
- If two tracks would get the same folder, the later one gets `-2` behind it. This is counted over all tracks of the film, so the address of a track doesn't depend on what else was chosen.
- No folder of a track can be inside that of another, and two can't differ only in capital letters.

**What belongs to a package**

Folders can be called anything, so `overwrite()` needs to know which are part of the package. A finished package has the list as comments at the end of `master.m3u8`, which players ignore:

```text
# Metopsis HLS package 1, checksum cb3bea68
# media video/720p
# media audio/en
# subtitles subtitles/en
```

- While a run works, and after a failure, the list is in the file `metopsis.package` instead. A finished package has no such file.
- A file is deleted only if its folder is in the list and its name is one that this library makes there. If there is anything else, or the list was changed, nothing is deleted.
- Before anything is deleted, the list is written to `metopsis.package`, and that goes last. So a deletion that was cut off can go on.
- A folder without a list is never deleted, whatever its files are called.
- If there are two lists, in `metopsis.package` and in `master.m3u8`, they must be the same.

## Decisions

By the reviewer, on 2026-12-24.

| Question | Decision | Why |
| --- | --- | --- |
| How are tracks chosen? | With the streams that ffprobe found. | Numbers mean different things to different people, and a wrong one would compile. |
| One pattern or three? | One for each kind. | Only the video has a quality, and it needs it. |
| Where is the list of folders? | In `master.m3u8`, and in a file only while there is none. | The folder looks as the owner described it. It was tried with hls.js, Chrome's own player and FFmpeg 9.1. |
| Why a checksum? | It notices a name that somebody replaced everywhere in the playlist. | A count didn't, and a foreign folder was deleted in a trial. It doesn't help against intent. |
| Packages from before there was a list | `overwrite()` refuses them. | Other tools use the same names, such as `video-720p`, and a trial deleted a package of FFmpeg. This was allowed at first, but only packages made during development are affected. |
| The address of the default track without video | Only in the variant. | With the address in both places, hls.js can't switch to another track. |

## Left out

Subtitles that are on by default, titles in folder names, other names for the files, several packages in one run.

## Limits

- Foreign files in a folder of the package, with names that the package uses too, are deleted with it.
- An input is only noticed inside the folder if it is a path. FFmpeg's `concat:` and similar addresses aren't looked into.
- If a tool removes the comments from `master.m3u8`, `overwrite()` refuses the folder.
- Safari, iPhones and Android weren't tried.
