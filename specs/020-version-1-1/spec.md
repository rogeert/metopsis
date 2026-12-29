# Spec 020: Version 1.1

**Created**: 2026-12-29

**Status**: Asked for by the owner. Built, not released.

**Input**: Owner: "Fix and implement all features", about the todo list of December 2026, and "Yes do that as well", about health and metrics with two optional dependencies of the starter.

This spec records what changes and why. Where an older spec says something else, this one counts.

## Fixes

1. **A full disk no longer gives a finished HLS package with holes.** FFmpeg 6.1 ends as if all went well when it can't write a segment. So Metopsis looks at every file that the playlists name before it writes the master playlist: whole boxes in MP4, whole packets in MPEG-TS. If one isn't complete, the run fails and says that the disk was probably full.
2. **The end of the program waits for the encryption**, up to 3 seconds. If it isn't finished by then, the unencrypted files are deleted.
3. **Exit code 255 counts as a signal only if FFmpeg says so in its log.** It also means "not permitted", for example without a driver for the graphics card. Such a run is now a usual failure: its files are deleted if that was asked for, and a job is tried again. `FFmpegFailedException.stoppedBySignal()` tells which one it was.
4. **More options with secrets are hidden**: the list in `Secrets` now has the options of FFmpeg 6.1 to 9.1 that take a key, a password or a header.
5. **Two runs can't write to the same HLS folder** through a link or after the lock file was deleted. See decision 9.
6. **An argument that the system can't pass on is refused.** On Linux and macOS, Java passes arguments in the encoding of the locale, with a question mark for each character that it doesn't have. The message names the solution, `LC_ALL=C.UTF-8`.
7. **FFmpeg is started outside the lock of the engine.** See decision 1.
8. **H.265 in MP4 and MOV is named `hvc1`**, because Apple's players accept nothing else. An own `-tag:v` still counts.
9. **GitHub builds and tests every push.** Linux on every push; Windows, macOS and the newest FFmpeg on `main` and by hand, because they cost more.
10. **`stop()` reaches a run that is encrypting.** It gets as long as FFmpeg gets for each step, and is then given up: the package is deleted, and the run is `ABORTED`.
11. **A run that is refused doesn't free the lock of the other one** on Linux and macOS. See decision 9.
12. **A single picture whose name has a number pattern**, such as `a%03d.png`: the failure now says that FFmpeg takes it for a series. `Input.of(Path)` still allows such names, because that is how a series of pictures is read.
13. **A very long `Duration` for `stop` no longer throws.**
14. **Tests that need a normal user or a UTF-8 locale are skipped** without them, and say why.
15. **Release leftovers**: the version is `1.1.0-SNAPSHOT`, and "Publish docs" compiles the examples first. The file of the reviewer names Opus 5.6, as the owner decided on 2026-12-23.
16. **Tidying**: lines have at most 120 characters, and the build checks it with Checkstyle, a build plugin only. `ServiceJobs` of the CLI is split into `ServiceJobs`, `JobTasks` and `JobFiles`. The names of the HDR curves are in one place, `VideoStream.isHdr()`.

## Features

| Feature | API |
| --- | --- |
| Percent and time left | `Progress.length`, `percent()`, `timeLeft()`, `FFmpegCommand.expectedLength(Duration)` |
| Audio filters | `Output.audioFilter(AudioFilter)` |
| Pictures for a seek bar | `SeekBarPreviews` |
| HLS in H.265 and AV1 | `HlsPackage.videoCodec(VideoCodec)`, and `videoEncoder` for all three codecs |
| HLS without encoding the video | `HlsPackage.copyVideo()` |
| A limit for the graphics card | `EngineSettings.withMaxOnGraphicsCard(int)`, `JobRequest.withGraphicsCard(boolean)` |
| Health and metrics | In the starter, with `spring-boot-health` and `micrometer-core` |

## Decisions

The reviewer ruled on 2026-12-29. The owner can overrule each one.

### 1. A stop while FFmpeg is being started

A job has its turn, but stays `QUEUED` until the start has returned. It keeps its turn and its key.

- The first reason to stop counts. If the start worked, the job becomes `RUNNING` and at once `STOPPING`. If it failed, the job is `CANCELLED` with that reason and isn't tried again; the failure stays in `attempts()`, `failedAttempts` and the log.
- `close` waits for the start.
- The time limit counts from `RUNNING`.
- Rejected: `CANCELLED` at once, with FFmpeg stopped in the background. A job that is finished would still have a process and write files.
- The cost: when the end of a job is visible, the next one may not run yet.

### 2. Percent and time left are in core

- Recipes and packages know their length. Other commands are told with `expectedLength`. Pictures have none, so `percent()` is empty.
- An input from `MediaInfo.input()` doesn't bring its length: options, filters and other inputs can change how much is written, and a wrong percentage is worse than none.
- FFmpeg 7 and 8 report the time of the stream that is furthest behind, so subtitles with pauses and sound that ends early hold it back. A package counts its pictures there instead. Packages without a picture, and commands that choose subtitles or a whole input, have no percentage if there can be subtitles. In other commands, a track that ends early makes the percentage too low; taking it away from every command with sound would cost more than it helps. The time never goes back.
- `percentOf(Duration)` is deprecated, and stays until 2.0.
- Rejected: in the engine. A caller without jobs would have nothing.

### 3. Audio filters

- `normalizeLoudness()`, `normalizeLoudness(lufs)`, `volume(decibels)`, `fadeIn`, `fadeOut` and `of(String)`, used like `VideoFilter`.
- Loudness takes one pass: `loudnorm` with -16 LUFS, a common loudness for speech and web video, a true peak of -1.5 dB and a range of 11 LU. `aresample=48000` follows, because `loudnorm` gives 192 kHz. The limits are -70 to -5 LUFS, those of FFmpeg.
- Volume goes from -60 to 60 dB.
- Refused together with `copyAudio()` and with an own `-af` or `-filter:a`.
- Rejected: two passes. A command is one run, and the difference is small for the web.

### 4. Pictures for a seek bar

- `SeekBarPreviews` is a task of its own: a folder with sheets of up to 100 pictures and `previews.vtt`, which is written last. The folder can't be inside an HLS package, which accepts only its own files.
- Only key frames are read, which is many times faster. `exact()` reads every picture.
- One picture every 1 to 10 seconds, so that most films get about 100. The caller can choose 1 to 60 seconds and a width of 16 to 320.
- Rejected: a recipe with the WebVTT text as a second step, because a caller can forget it; a setting of `HlsPackage`, because the previews are useful for MP4 too.

### 5. HLS in H.265 and AV1

- All sizes of a package have the same codec. The constant quality is 23 for H.264, 28 for H.265 and 35 for AV1. The limits are 100, 70 and 50 % of the table in spec 004.
- H.265 is named `hvc1` and gets closed groups of pictures. Its encoder may make a full key frame at any distance from the last one; otherwise a new scene just before the end of a segment made that segment twice as long. AV1 on the processor gets an average bit rate instead of a limit, because its encoder has none for a constant quality, and it ignores the preset.
- Metopsis reads the codec from the start file itself, for all three codecs. FFmpeg 6.1 and 7 give none for AV1, and FFmpeg 6.1, 8 and 9 give none for copied H.265.
- Always 8 bits, and HDR is converted. `MPEG_TS` is refused with both.

### 6. HLS without encoding the video

- `copyVideo()` gives one size, that of the film. The sound is still encoded.
- A film that doesn't fit is refused at once, with the reason: another codec, more than 8 bits, HDR, a rotation, interlaced lines or an unknown size. A run also refuses H.265 and AV1 with `MPEG_TS`, and an input with a start.
- A segment starts at a key frame of the film. If one is more than three times as long as asked for, a warning is logged. The playlist doesn't promise independent segments.
- `{quality}` is the smallest `HlsSize` that holds the film.
- Rejected: `copyVideoIfPossible()`. Whether a film is copied or encoded changes the time by a factor of a hundred, so the caller decides, by catching the exception. Also rejected: smaller sizes next to a copied one, because their segments would have to follow the key frames of the film.

### 7. A limit for the graphics card

- Only the caller says that a job uses the card, for every kind of task. The engine can't see it in a raw command or before a `TaskSource` is called, and half an answer would be a trap.
- Without `withMaxOnGraphicsCard`, there is one limit for all, as before.

### 8. Spring Boot

This replaces decision 6 of spec 008.

- Health: `metopsisHealthIndicator`, with `version`, `running` and `queued`. It is `DOWN` once the engine is closed, because then no job can run any more. `management.health.metopsis.enabled=false` turns it off.
- Metrics: the gauge `metopsis.jobs` (`state` = `queued`, `running`), the counter `metopsis.jobs.finished` (`state` = `completed`, `stopped`, `aborted`, `cancelled`, `failed`) and the timer `metopsis.jobs.duration` (the same states), from the start of FFmpeg to the end. A job that never started counts only in the counter.
- Names and keys of jobs are never tags: each would be a new row for ever, and they can be private.
- Both libraries are optional, so an application without them gets nothing new. The names belong to the stable list in the documentation.
- `CLAUDE.md` and the constitution still allow only two dependencies. Both need a change by the owner, the constitution with a new version.
- `jackson-annotations` is needed only to compile the starter (scope `provided`); without it, the compiler warns about a class of Spring Boot.

### 9. A static set in `FolderLock`

The set holds the folders that this process writes to, by the identity of the folder, or by its real path on Windows. It is an exception to "no mutable static state": on Linux and macOS a lock belongs to the whole process, and closing any channel to the file frees it. So the state is global whether Metopsis writes it down or not. Known limit: two copies of Metopsis in different class loaders don't see each other.

## Versions of FFmpeg

The tests of core ran with 6.1.1, 7.1.1, 8.1.2 and 9.1 on Linux. What was found:

- 7.1.1 can hang in `Recipes.trim` and `Recipes.join`, if a part has a track without any sound. FFmpeg then waits for itself, uses no processor time and must be killed. 6.1, 8.1 and 9.1 finish the same commands. The documentation advises against 7.1; version 1.0 has the same problem.
- 7 and 8 name the end of a thread differently from 9. Messages leave that out now, as with the others.
- 6 and 7 leave out the subtitles when they read a package. Players are not affected.
- The builds of 7, 8 and 9 used here have no zimg, and that of 7 no WebP. So converting HDR ran only with 6.1.

## Left out

- H.265 and AV1 with 10 bits or HDR in HLS.
- Several codecs in one package.
- Exact loudness in two passes.
