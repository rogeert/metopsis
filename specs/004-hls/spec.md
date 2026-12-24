# Feature Specification: HLS packages

**Feature**: `004-hls`

**Created**: 2026-12-23

**Status**: Implemented, and accepted by the owner on 2026-12-23

**Input**: The piece after the CLI, started on 2026-12-23 after the owner accepted the CLI. HLS (HTTP Live Streaming) is how websites and phones play video: a folder with the film in several picture sizes, cut into short pieces, and playlists that list them. The player picks the size that fits the connection. This piece adds it to `metopsis-core`; the engine and the CLI then use it.

## Usage

**Make a folder that any HLS player can play**

```java
FFmpeg ffmpeg = FFmpeg.find();
Path film = Path.of("holiday.mkv");
HlsPackage hls = HlsPackage.of(film, ffmpeg.probe(film), Path.of("holiday-stream"));
ffmpeg.run(hls);
// Give players holiday-stream/master.m3u8
```

This gives H.264 video in up to four sizes, none larger than the film, every audio track as AAC with its language, and every text subtitle track.

**Follow it, and stop it**

It is a run like any other:

```java
Duration length = info.duration().orElseThrow();
try (FFmpegRun run = ffmpeg.start(hls, progress -> show(progress.percentOf(length)))) {
    // run.stop() ends it early; the result says STOPPED, and what is there by then can be played
    run.await();
}
```

**Run it as a job**

```java
engine.submit("Holiday film for the website", hls);
```

**Choose the details**

```java
HlsPackage hls = HlsPackage.of(film, info, folder)
        .sizes(HlsSize.P1080, HlsSize.P720)
        .segmentLength(Duration.ofSeconds(4))
        .segmentFormat(HlsSegmentFormat.MPEG_TS)
        .preset(Preset.SLOW)
        .withoutUnsupportedSubtitles()
        .overwrite();
```

**Use only a part, or an address**

```java
Input part = Input.of(film).startAt(Duration.ofMinutes(2)).duration(Duration.ofMinutes(1));
HlsPackage hls = HlsPackage.of(part, info, folder);
```

## Public types

Four new types in `com.metopsis.core`. Everything else is package-private. The engine gets none.

| Type | What it is |
| --- | --- |
| `HlsPackage` | What to make, where, and with which settings. Immutable. |
| `HlsSize` | `P2160`, `P1440`, `P1080`, `P720`, `P480`, `P360`, `P240`. |
| `HlsSegmentFormat` | `FMP4` (the default) or `MPEG_TS` (for old players). |
| `FFmpegTask` | What FFmpeg can run: an `FFmpegCommand` or an `HlsPackage`. A sealed interface with `deleteOutputOnFailure()` and `arguments()`. |

`run` and `start` of `FFmpeg` and `submit` of `JobEngine` take an `FFmpegTask` where they took an `FFmpegCommand`. Source code that uses them stays as it is; compiled code must be compiled again.

`HlsPackage` has `of(Path, MediaInfo, Path)`, `of(Input, MediaInfo, Path)`, the settings above, and `masterPlaylist()`, the path to give to players.

`SubtitleStream` gets `isConvertible()`: whether FFmpeg can turn the subtitles into another text format.

## The folder

```text
holiday-stream/
  master.m3u8            the address for players; written last
  video/1080p/           index.m3u8, init.mp4, 00000.m4s, 00001.m4s, ...
  video/720p/
  audio/en/
  audio/de/
  subtitles/en/          index.m3u8, subtitles.vtt
```

The folders can be chosen since [spec 010](../010-hls-tracks-and-folders/spec.md), and so can the tracks. That spec also tells how a package knows its folders.

Names have only ASCII letters, digits, `-` and `.`, and playlists refer to files by relative addresses with `/`, so the folder can be moved, renamed and uploaded anywhere.

## Rules

**Sizes**

- A size is the box that the picture must fit in, turned for an upright picture. The shape of the picture is kept, so a 2.40:1 film gets 1920 x 800 in `P1080`.
- The picture is never made larger. A size that is larger than the film gives the film's own size. If several sizes give the same, only the smallest of them is made.
- Rotation and pixels that aren't square are taken into account, and width and height are even.
- Default: `P1080`, `P720`, `P480` and `P360`. `sizes` needs at least one.

| Size | P2160 | P1440 | P1080 | P720 | P480 | P360 | P240 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Box | 3840 x 2160 | 2560 x 1440 | 1920 x 1080 | 1280 x 720 | 854 x 480 | 640 x 360 | 426 x 240 |
| Limit in Mbit/s | 16 | 9 | 6 | 3.5 | 1.5 | 0.8 | 0.4 |

**Video**: the first video stream that isn't cover art. Without one, or if its size is unknown, it is refused, unless `withoutVideo()` is called. It becomes H.264, `yuv420p`, with constant quality 23 and about the limit above, over a buffer of twice the limit. A single segment can be slightly above it. It has at most 60 frames per second: recordings of a screen or a browser have times in milliseconds, which FFmpeg takes for 1000 frames per second and would fill up to that.

**HDR**: the colours of an HDR film look pale, because they aren't converted yet. The log has a warning that names the format.

**Audio**: every track becomes AAC with 128 kbit/s, in mono or stereo; more channels are mixed to stereo. More than 48 kHz become 48 kHz, because phones needn't play more. Mono below 44.1 kHz becomes 48 kHz too, because FFmpeg 9.1 can encode it for ever. Sound that starts late gets silence before it, so that it is cut like the picture. The first track that the film marks as default is the default, otherwise the first of all. A track with nothing in it, such as sound that is over before a part starts, is left out of the master playlist with a warning in the log.

**Subtitles**: every text track becomes one WebVTT file, which its playlist lists as one segment. None is the default, all may be chosen automatically, and tracks marked as forced stay forced. Subtitles from before the start of a part are left out. A cue that begins before the start and goes on after it is kept. FFmpeg can't convert tracks made of pictures (DVD, Blu-ray, DVB) and some text formats (teletext, TTML): the run is refused with a message that names them and says to call `withoutUnsupportedSubtitles()`. Only formats on a fixed list count as convertible, so an unknown one is refused too, before anything is touched.

**Names of tracks**: the title in the film if it has one, otherwise the English name of the language, otherwise "Audio 1". A `"` becomes `'`, control characters become spaces, and names are unique within a group. Languages get the shortest code there is, as HLS asks for: `eng` becomes `en`, both `ger` and `deu` become `de`, and `fil` stays. Text that is no language code is left out.

**Privacy**: tags and chapters of the film don't get into the package. Phones store the place of a recording there.

**Segments**: 6 seconds unless asked otherwise, from 1 to 60 seconds. Every size has a key frame at each boundary, so all sizes are cut at the same times.

**Times**: every track starts at 10 s, because a track that started at 0 would be moved by FFmpeg so that no time is below zero, and each by a different amount. Subtitles of a part can be further below zero, if key frames are far apart. So FFmpeg may not move those, and times below zero are removed afterwards. MPEG-TS gets no extra delay. The track of the film that starts first starts the package. If that is the sound, the picture and the subtitles come later by as much, the picture rounded to a frame, so that all stay in step. FFmpeg 6.1 also sees such a start in Matroska films with AAC, about 23 ms. Each WebVTT file has `X-TIMESTAMP-MAP=MPEGTS:0,LOCAL:00:00:00.000`.

**Times in fMP4**: the 10 s are in the segments themselves (`-hls_segment_options movflags=+frag_discont`). Otherwise FFmpeg writes them as an empty edit in `init.mp4` and counts the segments from 0. Chrome with hls.js then shows a film of 24 s as 34 s long, and black until it plays. Sound starts one AAC block before the 10 s, which is the encoder's lead-in. An ordinary edit for the delay of B-frames stays in `init.mp4`, as before.

**The master playlist**

- `BANDWIDTH` is the highest rate of a video segment plus the highest of an audio segment, `AVERAGE-BANDWIDTH` the same with averages. Both are worked out from the sizes and lengths of the segments.
- `CODECS` names video and audio. `RESOLUTION` and `FRAME-RATE` are set, and `EXT-X-INDEPENDENT-SEGMENTS`.
- Players start with the first size, so `P720` or the next smaller one comes first, then the others from the largest to the smallest.
- FFmpeg's own master playlist for each track, which tells the codec, is deleted.

**The folder**

- It is made if it is missing; its parent must exist. If it has anything in it, the run fails and says so.
- With `overwrite()`, the files of an earlier package are deleted first, also those of one that failed. If the folder has anything else in it, the run fails and nothing is deleted. Only the folders in the list of the package count, and in them only names that this library makes. Links count as something else and are never followed.
- Everything is checked before anything is deleted, and `master.m3u8` goes first. The old package is gone even if the new run then fails.
- With `deleteOutputOnFailure()` and without `overwrite()`, a run that fails leaves the folder empty. If anything foreign is in it by then, nothing is deleted.
- An input inside the folder is refused, also if its path is given as text.
- Only one run can write to a folder. It holds a lock on the file `metopsis.lock` in it, which also keeps out other programs, and deletes that file at the end. The file names the FFmpeg that writes there. If the program is killed, the file stays, and a new run is refused only as long as that FFmpeg goes on. On Linux and macOS, a run that is refused by another one of the same program may open the lock for other programs; runs of the same program stay out. This isn't tested.
- A path with `%d`, `%05d` or `%v` in it is refused, because FFmpeg would replace that.
- Making and clearing the folder is part of starting. In the engine, other calls wait for that, which can be long for a large package in a network folder.

**Old versions of FFmpeg**

- FFmpeg 6.1 makes the subtitles of a package, but leaves them out when it reads one, unless it gets `-strict experimental -allowed_extensions ALL`. Players are not affected.

**The end**

- The playlists of the subtitles and then `master.m3u8` are written after FFmpeg has ended, if the run is `COMPLETED` or `STOPPED` and every playlist it lists exists. It gets a temporary name first. So a folder with a `master.m3u8` can be played.
- After a failure or an `ABORTED` run there is none, nor after a stop before the first pieces, nor if the program ends in that moment.
- No method says that a run has ended before this is done.

**Errors**

What no later setting can change is refused by `of`. What a setting can still change, or what depends on the disk, is refused by `run` and `start`.

- `IllegalArgumentException` from `of`: neither video nor sound, or `%d` in the path of the folder. When the package is run or its arguments are asked for: no video or one of unknown size without `withoutVideo()`.
- `IllegalArgumentException` from `run` and `start`: subtitles that can't be converted. A job fails with it when its turn comes.
- `FFmpegFailedException` without an exit code: from `run` and `start` if the folder can't be used, from `run` and `await` if the playlists can't be written or the input gave no picture, such as a part after the end of the film.

## What the experiments showed

All on the owner's PC with FFmpeg 9.1 and generated clips.

| Question | Result |
| --- | --- |
| One run for all sizes, or one for each? | One: 60 s of 1080p in four sizes took 4.5 s in one run, 7.9 s in four. Segments were equally long in all sizes. |
| `-var_stream_map`, or one HLS output for each track? | With `-var_stream_map`, FFmpeg still renames `init.mp4` to `init_0.mp4` and so on. With backslashes in a path it fails, and writes `init.mp4` to the working folder. With `/` it works. One output for each track has the wanted names, and also needs `/`. |
| Who writes the master playlist? | FFmpeg's calls the tracks "audio_2" and "audio_3" and leaves out subtitles that are separate outputs. For each output, `-master_pl_name` gives its true bit rate and codec. |
| Are picture and sound in step? | Not by default: each output shifts its times so that none is below zero, and the picture came 59 ms late. If all outputs start at 10 s, they match exactly. MPEG-TS adds 1.4 s of its own unless `-muxdelay` and `-muxpreload` are 0; WebVTT files don't get that. |
| Subtitles | FFmpeg can't write HLS with subtitles only. It writes one `.vtt` file for a track, which a playlist may list as a single segment. FFmpeg read such a package back with the right times, but it ignores `X-TIMESTAMP-MAP`, so it can't prove that header. |
| Folder names | Spaces, apostrophes, umlauts and Chinese work. `%d` in the path of the folder can't be escaped. |
| Early stop | All playlists were closed properly. After a kill there are segments, but no playlists. |
| Tags | FFmpeg copies the place of a recording, the title and the comment into `init.mp4` unless told not to. |
| Late sound | It got shorter playlists than the picture, until it was filled with silence. |
| Odd sources | 29.97 and 1 frame per second, variable frame rate, a start time of 100 s, a start in the middle, no sound: all cut at the same times in every size. |
| Where are the 10 s in fMP4? | By default in an empty edit in `init.mp4`, with segments from 0. With `frag_discont` in the segments. `use_editlist=0` loses them, and without the 10 s the picture is 59 ms late again. FFmpeg reads both kinds alike, so only the bytes show the difference. |

## Decisions

All by the reviewer, on 2026-12-23 unless a row says otherwise.

| Question | Decision | Why |
| --- | --- | --- |
| How does a package fit in with runs and jobs? | A sealed type above `FFmpegCommand` and `HlsPackage`. | A command that secretly carries more steps would make its `arguments()` and `equals` untrue. A task that anyone can implement would be the start of a workflow system. Playlists written before the run would be there after a failure too, with bit rates that are wrong. |
| Subtitles that can't become WebVTT | Refuse unless `withoutUnsupportedSubtitles()` was called. One setting for pictures and unreadable text. A list of what works, not of what doesn't. | Leaving them out silently loses content. The caller has one question: may they be left out? An unknown format that failed later would do so after `overwrite()` had deleted the old package. |
| When is a film refused that can't fit? | At once, by `of`, if no setting can change it. Otherwise when it is run or its arguments are asked for. | The mistake shows as early as possible, but `withoutVideo()` and other settings can still come. |
| Default sizes | At most `P1080`. | 2160 lines in H.264 are slow and very large. |
| `overwrite()` | Deletes the earlier package, and only that. | Replacing files by name mixes old and new segments. Not offering it makes callers write their own, more dangerous delete. |
| Subtitles as one file or in pieces | One file. | It is valid HLS and needs no segmenter of our own. |
| HDR | Document it, and log a warning. | Refusing would block ordinary phone films. FFmpeg 9.1 seems to convert colours with `scale` alone; that is a later piece. |
| The start time in fMP4 (2026-12-24) | `frag_discont` for every fMP4 output, MPEG-TS unchanged. | It is the only option tried that fixes the fault alone and keeps the tracks in step. MPEG-TS refuses the option. |

## Left out

Encryption, DRM, live streams, signed links, hardware encoders, adding tracks to an existing package, uploading. Also: video codecs other than H.264, surround sound, pictures for the seek bar, removing interlace lines, converting HDR colours.

## User Scenarios & Testing

### User Story 1 - Make a package (Priority: P1)

**Independent Test**: Package a short generated film with two audio and two subtitle tracks and read it with FFmpeg.

1. **Given** a 1080p film, **When** it is packaged, **Then** there are four sizes, every playlist is valid and complete, every segment but the last is as long as asked to within a frame (for sound, one AAC block), and FFmpeg reads the master playlist from start to end without an error.
2. **Given** two audio and two subtitle tracks, **Then** all are in the master playlist with their languages, and their times match the film. Each WebVTT file has the header that ties its times to those of the segments.
3. **Given** any two sizes, **Then** their segments start at the same times, each with a key frame.
4. **Given** a film without sound, **Then** the package has none and can be played.
5. **Given** a film of 640 x 360, **Then** `P360` is the largest size. **Given** one of 1000 x 700, **Then** the largest has 1000 x 700.
6. **Given** an upright phone film that is stored lying down, **Then** its sizes are upright.
7. **Given** sound that starts at second 8, **Then** its segments start with those of the picture.
8. **Given** a film with the place of its recording, **Then** no file of the package has it.

### User Story 2 - Keep what is there (Priority: P1)

1. **Given** a folder with any file in it, **When** a run starts, **Then** it fails with the name of the folder and what to do, and the folder is unchanged.
2. **Given** `overwrite()` and an earlier package, **Then** no file of the earlier one is left.
3. **Given** `overwrite()` and a folder that also has a foreign file, **Then** the run fails and nothing is deleted. The same goes for a foreign file inside `video/720p`, and for a link.

### User Story 3 - Follow and stop (Priority: P2)

1. **Given** a running package, **Then** its progress goes from 0 to the length of the film once, not once for each size.
2. **When** it is stopped halfway, **Then** the package is shorter and can be played.
3. **When** it fails or is killed, **Then** there is no `master.m3u8`.

### User Story 4 - From the engine and the CLI (Priority: P2)

1. **Given** a job engine, **Then** a package is one job with one progress, and can wait, be stopped and fail like any other. If its folder can't be used, only that job fails and the next one starts.
2. **Given** the menu, **When** a film is picked, **Then** "For streaming (HLS)" is one of the goals and makes a folder next to the film. If the film has subtitles that streaming can't have, it says how many are left out.
3. **Given** a script, **Then** `metopsis start film.mkv folder --hls` does the same.

## Success Criteria

- **SC-001**: The first example has five lines and needs no knowledge of HLS.
- **SC-002**: Picture and sound of a package differ by less than one frame from the film.
- **SC-003**: The engine gets no new public type and knows nothing about HLS.
- **SC-004**: No new dependency.
