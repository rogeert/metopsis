# Feature Specification: Run FFmpeg and ffprobe

**Feature**: `001-run-ffmpeg` (module `metopsis-core`)

**Created**: 2026-12-23

**Status**: Built, to be reviewed by the owner

**Input**: metopsis-core runs FFmpeg and ffprobe. A Java developer adds one dependency and, in about five lines, probes a file or converts it with progress.

## Usage

These examples compile against the proposed API.

**Probe a file**

```java
FFmpeg ffmpeg = FFmpeg.find();
MediaInfo movie = ffmpeg.probe(Path.of("movie.mkv"));

System.out.println(movie.duration());
movie.videoStreams().forEach(v -> System.out.println(v.width() + "x" + v.height()));
movie.audioStreams().forEach(a -> System.out.println(a.language() + ", " + a.channels() + " channels"));
```

**Convert with progress**

```java
Path source = Path.of("movie.mkv");
Duration length = ffmpeg.probe(source).duration().orElseThrow();

FFmpegCommand command = FFmpegCommand.of(
                Input.of(source),
                Output.of(Path.of("movie.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC))
        .overwrite();

ffmpeg.run(command, progress -> progress.percent().ifPresent(percent -> System.out.printf("%.0f%%%n", percent)));
```

**Decide from what was probed**

```java
VideoStream video = movie.videoStreams().getFirst();
Output phone = Output.of(Path.of("phone.mp4"))
        .map(video)
        .map(movie.audioStreams().getFirst())
        .audioCodec(AudioCodec.AAC)
        .audioKbps(192);

phone = video.hasCodec(VideoCodec.H264)
        ? phone.copyVideo()
        : phone.videoCodec(VideoCodec.H264).crf(20).preset(Preset.SLOW);
```

**Run in the background and stop**

With a movie that takes longer than 10 seconds to convert:

```java
try (FFmpegRun run = ffmpeg.start(command)) {
    Thread.sleep(Duration.ofSeconds(10));
    run.progress().ifPresent(p -> System.out.println("Written so far: " + p.time()));

    run.stop();
    RunResult result = run.await();
    System.out.println(result.ending()); // STOPPED: the file is shorter, but playable
}
```

**Raw arguments, the escape hatch**

```java
ffmpeg.run(FFmpegCommand.raw("-i", "movie.mkv", "-vf", "scale=1280:-2", "-c:a", "copy", "small.mkv"));
```

**When something goes wrong**

`run` throws, so a failure cannot be missed. The message says what to do:

```text
C:\films\movie.mp4 already exists, so nothing was written.
Call overwrite() on the command to replace it, or choose another output.
```

An output can stand for many files. They are safe too:

```java
FFmpegCommand pictures = FFmpegCommand.of(film, Output.of(Path.of("s-%03d.png")));
pictures.existingOutputs();        // [s-001.png, s-002.png, ...]
ffmpeg.run(pictures);              // fails: s-001.png already exists, and so do 41 more files.
ffmpeg.run(pictures.overwrite());  // replaces the numbers it makes, and deletes nothing
```

## Public types

26 types, all in `com.metopsis.core`, plus the enum `RunResult.Ending` inside `RunResult`. Everything else is package-private. Signatures are in [contracts/public-api.md](contracts/public-api.md).

| Type | What it is |
| --- | --- |
| `FFmpeg` | The entry point: finds FFmpeg, then probes, runs or starts. |
| `FFmpegCommand` | An immutable FFmpeg command. |
| `Input` | An input file or URL with its own options. |
| `Output` | An output file or URL with its own options. |
| `FFmpegRun` | A command running in the background: wait, stop, follow progress. |
| `Progress` | How far a run is: media time, frames, speed, bytes written. |
| `RunResult` | How a run ended: completed, stopped or aborted, with the errors FFmpeg logged. |
| `MediaInfo` | What ffprobe found: container facts, streams, chapters, tags. |
| `MediaStream` | Sealed parent of the four stream types. |
| `VideoStream` | Size, rotation, frame rate, pixel format; also cover art. |
| `AudioStream` | Sample rate, channels, layout. |
| `SubtitleStream` | A subtitle track. |
| `OtherStream` | Any other stream, such as data or an attachment. |
| `Chapter` | Start, end and title. |
| `VideoCodec` | Video codecs, such as `H264`, to encode with or compare with. |
| `AudioCodec` | Audio codecs, such as `AAC`. |
| `SubtitleCodec` | Subtitle formats, such as `SUBRIP`. |
| `Container` | File formats, such as `MP4`. |
| `PixelFormat` | Common pixel formats, such as `YUV420P`. |
| `Preset` | Encoding speed against file size, from `ULTRAFAST` to `VERYSLOW`. |
| `StreamType` | Video, audio, subtitle, data or attachment. |
| `Disposition` | What a stream is marked as, such as `DEFAULT` or `FORCED`. |
| `Rotation` | How a player must turn the picture. |
| `FFmpegException` | Sealed parent of the two exceptions below. |
| `FFmpegUnavailableException` | FFmpeg is missing, too old or cannot be started. |
| `FFmpegFailedException` | FFmpeg or ffprobe ran and failed. |

## User Scenarios & Testing

### User Story 1 - Probe a file (Priority: P1)

A developer wants the duration, size and tracks of a media file without learning ffprobe's options or JSON.

**Why this priority**: It is the smallest useful feature, and it proves that finding and running the tools works.

**Independent Test**: Probe a generated file with known streams and compare every field.

**Acceptance Scenarios**:

1. **Given** FFmpeg on the `PATH`, **When** a file with video, audio, subtitles and two chapters is probed, **Then** each is returned as a typed value with the right facts.
2. **Given** no FFmpeg anywhere, **When** `FFmpeg.find()` is called, **Then** it throws, listing where it looked and how to fix it.
3. **Given** a missing or unreadable file, **When** it is probed, **Then** the exception names the file and ffprobe's reason.
4. **Given** a file whose duration is unknown, **When** it is probed, **Then** the duration is empty, never zero.

---

### User Story 2 - Convert a file with progress (Priority: P2)

A developer wants to convert a file and show a percentage while it runs.

**Why this priority**: This is the main reason to use FFmpeg from Java.

**Independent Test**: Convert a generated file, check that progress never goes back, ends within 2% of the length for media of at least 4 seconds, and that the output can be probed.

**Acceptance Scenarios**:

1. **Given** a valid command, **When** it runs, **Then** the call returns after FFmpeg has finished and the last progress has been delivered.
2. **Given** an output that exists and no `overwrite()`, **When** the command runs, **Then** it fails at once, the file is untouched and nothing waits for input.
3. **Given** a listener that throws or is slow, **When** the command runs, **Then** the conversion still completes.
4. **Given** a log line at fatal level, no progress and exit code 0, **When** the run ends, **Then** it counts as failed.

---

### User Story 3 - Run in the background and stop (Priority: P3)

A developer starts a long run, follows it, and can stop it without leaving a broken file or a stray process.

**Why this priority**: The job engine is built on this.

**Independent Test**: Start a long run, stop it, probe the output, and check that no process is left.

**Acceptance Scenarios**:

1. **Given** a running conversion, **When** it is stopped, **Then** the result is `STOPPED` and the output is playable.
2. **Given** a process that ignores the request, **When** the grace period passes, **Then** the whole process tree is killed and the result is `ABORTED`.
3. **Given** a thread waiting in `run`, **When** it is interrupted, **Then** FFmpeg is stopped, and `InterruptedException` is thrown once its processes are gone.
4. **Given** a handle in try-with-resources, **When** the block ends, **Then** no FFmpeg process of that run is left.

---

### User Story 4 - Use raw arguments (Priority: P4)

A developer has a working command line and wants to run it as it is.

**Why this priority**: No typed API covers all of FFmpeg, so there must always be a way through.

**Independent Test**: Compare the full argument list of a raw command.

**Acceptance Scenarios**:

1. **Given** raw arguments, **When** the command is built, **Then** they are passed on unchanged and in order, after the arguments Metopsis needs.
2. **Given** a raw argument that Metopsis controls, such as `-y`, **When** the command is built, **Then** it is rejected with the name of the method to use.

### Edge Cases

- File names that start with `-`, contain `:`, spaces, quotes or non-ASCII characters.
- Arguments that contain double quotes, on Windows. Java passes these on wrongly by itself; see [research.md](research.md).
- `ffmpeg` is a launcher that starts the real FFmpeg as a child, as with Chocolatey.
- A stream type that the input doesn't have.
- A codec, disposition or stream type that is newer than Metopsis.
- A quality setting for a codec without one, or for a copied stream.
- Damaged input: FFmpeg logs errors but may still exit with 0.
- Stopping before the first frame, stopping twice, or stopping after the end.
- Reading from stdin or writing to stdout: rejected, because Metopsis uses both.
- A version that isn't a release number, such as a nightly build.

## Requirements

### Functional Requirements

**Finding FFmpeg**

- **FR-001**: `FFmpeg.in(folder)` MUST use only that folder, or its `bin` folder. `FFmpeg.find()` MUST look at the environment variable `METOPSIS_FFMPEG_HOME`, then at the `PATH`.
- **FR-002**: A folder that was given, by argument or variable, but has no `ffmpeg` and `ffprobe` MUST be an error. It MUST NOT fall through to the next place.
- **FR-003**: The versions of both tools MUST be checked once, when FFmpeg is found. A release older than the minimum is an error that names both versions. An unrecognised version is accepted with a logged warning.

**Probing**

- **FR-004**: Probing MUST return immutable values for the container, video, audio, subtitle and other streams, chapters and tags.
- **FR-005**: A fact that ffprobe does not report MUST be empty where the type allows it, never an invented value. The same holds for progress: audio has no frame count, and some outputs have no size. No progress is reported before FFmpeg gives a time.
- **FR-006**: The original JSON MUST stay available, and the container and each stream MUST offer the plain values without a typed field by FFmpeg's own name, so that no JSON library is needed to reach them.

**Describing a command**

- **FR-007**: A command MUST be an immutable value whose complete argument list can be read without running it.
- **FR-008**: Arguments MUST always be a list, never a shell string, and MUST reach FFmpeg unchanged on every operating system.
- **FR-009**: Options MUST be written directly before the input or output they belong to.
- **FR-010**: Every command MUST contain exactly one of `-y` and `-n`. The default is `-n`.
- **FR-010a**: Without `overwrite()`, a run MUST fail before anything is written if a file exists under a name that was given as an output, whatever FFmpeg would do with it. For a numbered name, that is every file of the series from its first number on. The message names the first such file. `existingOutputs()` MUST tell the same without running anything; only in a raw command, a single file directly after an unknown option can be missing there, and FFmpeg keeps that one itself. See "Outputs that exist".
- **FR-010b**: After `deleteOutputOnFailure()`, a run that fails by itself MUST delete the files that are certain to be its own, and nothing else: single files that didn't exist before and were there when FFmpeg first reported progress. Not with `overwrite()`, and not after a stop or a signal that FFmpeg reports in its log (exit code 255). See `009-job-engine-for-java`.
- **FR-011**: Any FFmpeg option MUST be usable on an input, an output or the whole command, and a complete raw argument list MUST be accepted.
- **FR-011a**: A run MUST tell at any time what FFmpeg has logged, with number, time and level: the first 100 and the last 400 lines, each up to 1000 characters.
- **FR-011b**: In that log, in errors, failure messages and SLF4J, logins and the values after `?` in addresses MUST be replaced by `***`, and so must the values of options that take a secret, such as `-headers`, `-cookies` and `-passphrase`; the list is in `Secrets`. The command line in the exception and `arguments()` stay exact.
- **FR-012**: Arguments that Metopsis controls (overwriting, progress, log level, stdin and stdout) MUST be rejected with a message that names the alternative.

**Types instead of text**

- **FR-013**: Codecs, containers, presets, pixel formats, stream types, dispositions, rotation and endings MUST be enums. A caller MUST NOT need to type an FFmpeg name for anything the enums cover.
- **FR-014**: What ffprobe reports from an open set (codec, pixel format, container) MUST keep FFmpeg's text and MUST be comparable with the enums. A value Metopsis doesn't know MUST NOT make probing fail.
- **FR-015**: An encoder outside the enums MUST be usable by name, through `videoEncoder` or `audioEncoder`.
- **FR-016**: A setting that the chosen codec does not support MUST be rejected by `FFmpegCommand.of`, whatever the order of the calls, with the codecs that do support it. FFmpeg itself can ignore such a setting without failing.
- **FR-017**: `option(...)` and `raw(...)` MUST be documented as the escape hatch, not as the normal way.

**Running**

- **FR-018**: A command MUST be runnable while the caller waits, or in the background with a handle to wait, stop and follow progress.
- **FR-019**: Progress MUST come from `-progress pipe:1`, never from parsing the log.
- **FR-020**: Stdout and stderr MUST always be drained, whatever the listener does.
- **FR-021**: A run MUST count as failed if the exit code is not 0, unless the caller stopped it. It also counts as failed if FFmpeg logged a line at fatal or panic level and never reported progress: FFmpeg 6.1 ends with 0 when an output exists. Once it has reported progress, such a line doesn't count, because the tags of a film can look like one.
- **FR-022**: Errors that FFmpeg logged during a successful run MUST be in the result, because damaged input can still exit with 0.
- **FR-023**: A listener that throws MUST NOT affect the run. The first exception is logged. A slow listener skips older updates. The run waits up to 5 seconds for it to take the last one, and no call starts after `run` or `await` has returned.

**Stopping**

- **FR-024**: Stopping MUST go from `q` on stdin, to terminate, to killing the process tree, with a grace period after each step. A child is only killed if it is proven to belong to the run, by its parent, start time and program as well as its ID; in doubt it is left alone. On Windows, where Java has no gentle terminate, that step is skipped.
- **FR-025**: Interrupting `run` or `probe` MUST stop the process, with a grace period after each step (FR-024) of 3 seconds for FFmpeg and none for ffprobe, which has no file to finish, and rethrow `InterruptedException` only when no process of the run is left. Interrupting `await` on a handle MUST end only that wait; the run goes on until `stop` or `close`.
- **FR-026**: Closing a handle MUST stop the run, and MUST NOT return while a process that is proven to belong to it (FR-024) is alive, unless the system refuses to end it. If the run had failed and nobody asked for its result, the failure is logged as a warning.
- **FR-027**: When the JVM exits normally, by `System.exit` or by Ctrl+C, every running FFmpeg MUST be stopped, and a new run or probe MUST be refused with a clear message. A background run does not keep the JVM alive. If the JVM itself is killed, this is not possible; see decision 5.

**Errors**

- **FR-028**: Every exception MUST say what failed, with which file or argument, and what to do next. A failed run also carries the exit code, the logged errors and the command line.

### Out of scope

HLS, ready-made recipes, a filter graph builder, hardware profiles, the job engine, and streaming media through stdin or stdout.

### Key Entities

- **Command**: inputs, outputs, their options and the overwrite choice.
- **Run**: one execution of a command, which ends as completed, stopped, aborted or failed.
- **Media info**: a container with streams, chapters and tags.

## Success Criteria

- **SC-001**: A developer can probe a file in 2 statements and convert one with progress in 4 more, after adding one dependency.
- **SC-002**: The only library that `metopsis-core` brings into a project is `slf4j-api`.
- **SC-003**: After a stop, a close, an interrupted `run` or a normal JVM exit, no process of the run is left, in every test on Windows and Linux.
- **SC-004**: A conversion that is stopped normally leaves a file that can be probed.
- **SC-005**: Every argument that Metopsis builds is covered by a test comparing the full list.
- **SC-006**: The build passes on a machine without FFmpeg; only the tests that need it are skipped.

## Acceptance criteria for this piece

- [x] The five code examples above compile and run. The test uses a smaller picture, a shorter wait and an input read at playing speed, so that it takes seconds.
- [ ] Every requirement has at least one test. Open: the exact 3 seconds of FR-025. FR-017 is documentation.
- [x] `mvnw verify` passes with and without FFmpeg installed.
- [x] There are 26 public types plus one nested enum, or fewer.
- [x] No example uses an FFmpeg name as text, except the raw one.
- [x] Every FFmpeg flag, ffprobe key and environment variable name is defined once in the main code.
- [x] The documentation says what was tested: FFmpeg 9.1 on Windows and Linux, 6.1.1 on Linux. Versions from 6.1 are accepted.
- [x] Every public type and method has a short Javadoc comment.

## Decisions

The owner asked the Fable reviewer to make these decisions, and can overrule each one. It ruled on 2026-12-23.

| # | Question | Ruling | Reason |
| --- | --- | --- | --- |
| 1 | The output exists and nothing was said? | Fail (`-n`), unless `overwrite()` is called. | A library that replaces a file because the caller said nothing can't be trusted. |
| 2 | Checked or unchecked exceptions? | Unchecked, except `InterruptedException`. | Short code, usable in lambdas; the sealed parent still catches everything at once. |
| 3 | Oldest FFmpeg version? | 6.1, on condition that it is tested before version 1.0. | Ubuntu 24.04 ships it. Tested on Ubuntu 24.04 with its FFmpeg 6.1.1; on Windows only 9.1 was tested. |
| 4 | How long to wait after `q`? | 10 seconds, changeable per stop. | Enough for a normal MP4, short enough for a service that shuts down. |
| 5 | FFmpeg survives a killed JVM. Accept that? | Yes, and document it. | Preventing it needs native code per operating system. |
| 6 | Which settings get typed methods? | The ones in the contract. | They cover a normal conversion. Resizing and frame rate belong with filters, later. |
| 7 | How to name an encoder the enums don't have? | `videoEncoder(String)` and `audioEncoder(String)`. | The IDE lists the enums, and text is visibly the exception. |
| 8 | Hardware encoders now? | Later, with hardware profiles. | Their settings differ per vendor and computer. |
| 9 | Which encoder for AV1? | `libaom-av1`, always with `-cpu-used 6`. | This computer's FFmpeg has no `libsvtav1`. At its default speed, libaom is too slow to use. |
| 10 | Are probe results records? | Yes, and they may gain fields until 1.0. The Javadoc says so. | Records fit principle II, and `properties()` reaches what has no field yet. |
| 11 | One of several threads waiting for a run is interrupted? | Only that wait ends; the run goes on. An interrupted `run` or `probe` stops its own process. | `Future.get` and `Process.waitFor` work this way, and the job engine will have a thread watching each run. |
| 12 | Unknown width, height, sample rate or channels? | A plain `int`, where 0 means unknown. | ffprobe itself reports 0. |

## Outputs that exist

Added on 2026-12-23, because the owner asked to close this gap: `-n` keeps an existing file only if the output is a single one. About 80 commands were tried with FFmpeg 9.1 on Windows, and with 6.1.1 and 9.1 on Linux. They all treat the same files alike, except for numbers with more than 19 digits.

| Output | FFmpeg with `-n` | Metopsis |
| --- | --- | --- |
| One file | Keeps it | Protects it |
| Playlist of `hls`, manifest of `dash` | Replaces it | Protects it |
| Numbered pictures, also with a number in the folder, `-start_number`, `-frame_pts` or `-update` | Replaces them | Protects them |
| `segment`, `ssegment`, also with `-segment_wrap` or `-segment_list` | Replaces them | Protects them |
| `-hls_segment_filename` | Replaces them | Protects them |
| Segments that `hls` and `dash` name themselves, `init.mp4`, `-master_pl_name`, `%v` | Replaces them | **Not protected** |
| `-strftime` | Replaces them | **Not protected** |
| Numbers with more than 19 digits, such as `%020d`, on FFmpeg 6.1.1 | Cuts them to 19, so the files replace each other and existing ones | **Not protected** |
| Targets of `tee` and `smoothstreaming` | Replaces them | **Not protected** |
| Logs, statistics, files named inside filters, `-sdp_file` | Replaces most | **Not protected** |

The Javadoc and the README name what isn't protected, and advise a folder of its own for it.

The reviewer ruled:

| Question | Ruling | Reason |
| --- | --- | --- |
| Refuse what can't be foreseen? | No, document it. | Every first run of `hls` or `dash` would be refused, and people would always call `overwrite()`. |
| How are outputs found among raw arguments? | Typed commands know their outputs. In raw ones, a file name after an option that Metopsis doesn't know is read both ways, as its value and as an output. Only some common ones, such as `-an` and `-metadata`, are known. | A full list of FFmpeg's options goes out of date. Reading it one way lost files, or mixed up the options of two outputs. |
| When is a numbered name a series? | Unless the format or the ending is known to give one file, such as `.mkv`. A test runs every such ending. | FFmpeg's help leaves out some pictures, such as `.webp`. A wrong refusal has a way out, a lost picture doesn't. |
| Numbers below `-start_number`? | They don't count. | People go on with a series that way. |
| `-frames:v`? | Ignored: `-frames:v 1 s-%d.png` fails if only `s-3.png` exists. | Reading it right needs all its spellings, and the number of streams. |
| `overwrite()` for a series? | Replaces what gets the same number. The rest of a longer earlier run stays. | Deleting files because their names match is the more dangerous mistake. |
| Files made after the check? | They can be replaced, and the Javadoc says so. | Nothing can prevent it for a series. |
| The folder can't be listed? | The run fails and says so. | Otherwise it would start unchecked. |
| Numbers with more than 19 digits on FFmpeg 6.1.1? | Document it. 9.1 makes the right files. `-hls_segment_filename` wasn't tried with 6.1.1. | The new files are ruined there anyway, and refusing the name would block a command that works with 9.1. |

A command with `-hls_flags append_list` on an existing playlist worked without `overwrite()` before, and needs it now. It still appends.

## Assumptions

- The developer installs FFmpeg; Metopsis does not download it.
- One `FFmpeg` object is shared by many threads and runs.
- A probe that takes longer than 30 seconds is stopped, and the error names that limit. The same limit holds for reading the version.
- Relative folders in the `PATH` are ignored, so that a program in the current folder is never started by accident.
- At level info, FFmpeg writes the description of its tracks in pieces. An error that another of its threads logs in between is then part of that line, and missing in `errors()`. In a trial with damaged films this happened in 19 of 100 runs. The exit code still counts.
- There is no time limit for runs. A caller can stop a run, and the job engine can add limits later.
