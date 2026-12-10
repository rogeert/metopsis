---
sidebar_position: 1
title: Overview
---

# Core overview

`metopsis-core` depends on nothing but the SLF4J API. Its packages:

| Package | Contents |
|---|---|
| `com.metopsis.core` | `FFmpegBinary` (location, version, capabilities), `FFmpeg` (runs commands), `FFprobe` |
| `core.command` | the command model: `FFmpegCommand`, `Input`, `Output`, `StreamSpecifier` |
| `core.filter` | `FilterGraph`, `FilterChain`, `Filters`; escaping is handled for you |
| `core.execution` | `Execution`, `ExecutionOptions`, the sealed `ExecutionResult`, `Progress` |
| `core.probe` | `ProbeResult` and the sealed `StreamInfo` (`VideoStream`, `AudioStream`, `SubtitleStream`, `OtherStream`) |
| `core.hls` | a strict HLS playlist parser and writer |
| `core.media` | recipes: `VideoCodec`, ladders, `HardwareProfile`, HLS packaging (`media.packaging`), stream extraction (`media.extract`) |

## Principles

- **Commands, not strings.** Arguments are rendered into a vector and started with `ProcessBuilder`. There
  is no shell, so nothing needs quoting and nothing can be injected.
- **Exit code 0 is not enough.** FFmpeg ends some refusals with exit status 0 after a `fatal` log line (for
  example `-n` with an output that exists). Any fatal line makes the result `Failed`.
- **Progress is read from `-progress pipe:1`.** That is structured key/value output, so nothing depends on
  scraping stderr.
- **Stopping escalates.** `cancel()` first sends `q` on stdin, so FFmpeg finalizes the file. After the grace
  period it sends SIGTERM, and then kills the whole process tree. Interrupting a thread blocked in `await()`
  or `run()` stops FFmpeg the same way.
- **Your callbacks can't stall FFmpeg.** Output streams are drained on virtual threads, and an exception in
  a progress or log callback is contained.
- **Planning is pure.** `HlsPlanner` and `StreamExtraction` only compute. They return plans that you can
  show, store or test without running FFmpeg.

## Exceptions

All exceptions are unchecked and extend `MetopsisException`. `InterruptedException` is declared on the
methods that block (`probe`, `run`, `await`) and is never swallowed: restore the interrupt flag or
propagate it. See [Exceptions](../reference/exceptions).
