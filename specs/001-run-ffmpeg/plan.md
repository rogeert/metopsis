# Implementation Plan: Run FFmpeg and ffprobe

**Feature**: `001-run-ffmpeg` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

`metopsis-core` gets one entry point, `FFmpeg`, that finds the tools, probes files and runs commands. Commands and results are immutable values. All process handling is in one package-private class, used by both FFmpeg and ffprobe.

## Technical Context

**Language/Version**: Java 25, no preview features

**Primary Dependencies**: `slf4j-api`, added with this piece

**Storage**: none

**Testing**: JUnit 6 and AssertJ

**Target Platform**: Windows, Linux and macOS

**Project Type**: library

**Performance Goals**: no measurable cost next to FFmpeg itself

**Constraints**: only `slf4j-api` at compile scope; no static mutable state

**Scale/Scope**: 26 public types plus `RunResult.Ending`, 10 enums in all; about 14 internal classes

## Constitution Check

| Principle | Result |
| --- | --- |
| I. Easy integration first | Pass. One entry point, one dependency, no framework. |
| II. Immutable data and sealed types | Pass. Records and immutable classes; streams and exceptions are sealed. |
| III. Tests with behaviour | Pass. See the test approach. |
| IV. Exact argument tests | Pass. `arguments()` needs no FFmpeg. |
| V. No abstraction without a second use | Pass. No public interface except the sealed `MediaStream`; `java.util.function.Consumer` is used instead of a listener type. |
| VI. No hidden global state | Pass. One shutdown hook per run, no static list. The environment variable is read only by `find()`, and is documented there. |
| VII. Errors say what to do | Pass. Common failures get their own advice. |
| VIII. Owner reviews every piece | Pass. This piece stops at the spec. |
| IX. No magic strings or numbers | Pass. Enums for callers; flags and keys are defined once inside. |

Checked again after the design: no violations.

## Internal design

```text
FFmpeg ──► BinaryFinder             finds the executables
  │
  ├─ find, in ──► VersionCheck ──► CapturedProcess
  │
  ├─ probe ──► Prober ──► CapturedProcess ──► JsonReader ──► MediaInfoMapper ──► MediaInfo
  │
  └─ start ──► SupervisedProcess ──► FFmpegRun ──► RunResult
                 ├─ ShutdownGuard       stops the process when the JVM exits
                 ├─ StopSequence        q, terminate, kill the tree
                 │    └─ OwnProcesses   which processes are proven ours
                 ├─ ProgressParser      stdout into Progress
                 ├─ ProgressDelivery    latest value to the listener
                 ├─ LogCollector        stderr: errors, fatal lines
                 └─ WindowsArguments    quote escaping
```

`CapturedProcess` runs a short tool on a `SupervisedProcess`, for at most 30 seconds, and keeps its answer.

FFmpeg's own words are defined once each:

- `Flag`: an enum of the FFmpeg and ffprobe flags that Metopsis writes or rejects.
- `ProbeKey`: an enum of the JSON keys that it reads.
- `LogLevel`: an enum of FFmpeg's log levels.
- `Secrets`: hides logins and tokens in what people see.
- Each public enum holds its own FFmpeg names, not visible to callers.
- Other fixed values, such as `METOPSIS_FFMPEG_HOME` and the grace periods, are named constants in the class that uses them.

`FailureAdvice` turns known FFmpeg errors into the "what to do" part of a message.

`OutputReader` is the seam between a process and what reads its stdout: `ProgressDelivery` for FFmpeg, a plain collector for ffprobe.

### Patterns, and why

| Pattern | Where | Reason |
| --- | --- | --- |
| Facade | `FFmpeg` | One obvious place to start; the process code stays hidden. |
| Immutable value with fluent methods | `FFmpegCommand`, `Input`, `Output` | Reads like a builder, but there is no `build()` to forget and values can be shared and reused. |
| Static factory methods | `find`, `in`, `of`, `raw` | The name says what happens, which a constructor can't. |
| Sealed types with pattern matching | `MediaStream`, `FFmpegException` | The compiler checks that every case is handled. |
| Enum with data | `VideoCodec` and the other enums | The FFmpeg name and the allowed settings sit next to the constant, so no `switch` or lookup table can drift from it. |
| Handle in try-with-resources | `FFmpegRun` | Closing guarantees that no process is left. |
| Composition | `SupervisedProcess` | FFmpeg and ffprobe share one supervisor, so the hard process rules exist once. |

There is deliberately no builder, no factory interface and no plug-in point: none has a second use yet.

### Threads of a run

Two ordinary daemon threads read stdout and stderr. Two virtual threads call the listener and wait for the end. The result is set only after both streams are read to the end, for at most 5 seconds each once the processes are gone, and the listener has had its last update, or 5 seconds have passed. A thread for the stop sequence exists only while stopping.

`stop()` may be called from inside the listener. `close()` called there waits for the processes, but not for the listener. `await()` called there throws, because it would wait for itself.

### Small print

- All text from the tools is read as UTF-8.
- Descendants are listed only while their parent runs, and kept with their start times. `OwnProcesses` decides, over plain data, which are proven ours and may be killed. In doubt nothing is killed.
- During JVM shutdown the grace period is 3 seconds, so an exit is never held up for long.

## Test approach

| Kind | What it proves | Needs FFmpeg |
| --- | --- | --- |
| Exact argument tests | The full list, in order, for every method and enum constant; rejected arguments and settings; the ffprobe list; settings in both orders; quote escaping. These keep literal text on purpose: a test that used our constants would not notice a wrong one. | No |
| Unknown value tests | Unknown codecs, dispositions and stream types never fail a probe | No |
| Parser tests | Progress (also audio only and without a size), log lines, JSON and media info, from saved real output | No |
| Fake process tests | Exit codes, fatal line with exit code 0, floods on both streams, a process that ignores `q`, a child process, throwing, slow and stuck listeners, `await()` in a listener, an interrupted `run` (the process must be gone when the exception arrives), an interrupted `await` (the process lives on, and a second waiter gets the result), `close()` after a failure | No |
| JVM exit test | A second JVM exits normally and its fake process ends; a run that ends or starts during the shutdown | No |
| Windows argument test | Quotes arrive intact in a JVM with each of the two process modes | No |
| Integration tests | The usage examples, `mapIfPresent` with and without a match, every codec that the installed FFmpeg has, difficult file names, an existing output, and stop then probe | Yes |

The fake process is a small Java program in the test folder, started with the same JDK. It is a real process, so pipes, exit codes and killing are tested for real on every system.

Integration tests generate their own media with FFmpeg's test sources, so no video files are stored. They skip themselves when FFmpeg is missing, and run in `mvnw verify` with the other tests. With `-Dmetopsis.requireFFmpeg=true`, a missing FFmpeg is a failure instead, so a build server can't lose these tests unnoticed.

## Project Structure

### Documentation (this feature)

```text
specs/001-run-ffmpeg/
├── spec.md                      usage, public types, requirements, decisions
├── plan.md                      this file
├── research.md                  what was tested, and the choices that follow
├── data-model.md                rules for commands, runs and media info
├── contracts/public-api.md      all public signatures, exact arguments
├── quickstart.md                how to check the finished piece
└── checklists/requirements.md   spec quality check
```

### Source Code (repository root)

```text
metopsis-core/
├── pom.xml                                   adds slf4j-api, and slf4j-simple for the tests
└── src/
    ├── main/java/com/metopsis/core/          public types and package-private classes
    └── test/
        ├── java/com/metopsis/core/           tests and the fake process
        └── resources/com/metopsis/core/      saved ffprobe and progress output
```

**Structure Decision**: One package. Java then hides the internal classes by itself, with no `internal` package that users could still import.

## Suggested order

Each step can be reviewed on its own: (1) commands and their exact arguments, without `map(MediaStream)`, which needs the probe types, (2) the supervised process with the fake process tests, (3) finding FFmpeg and probing, with `map(MediaStream)`, (4) running with progress and stopping, with the integration tests.
