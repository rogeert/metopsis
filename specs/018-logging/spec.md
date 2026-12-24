# Feature Specification: Logging

**Feature**: `018-logging`

**Created**: 2026-12-24

**Status**: Built

**Input**: The owner on 2026-12-24: "what is the logging setup? Does it have good logging levels in the lib?", and "yes" to the improvements below.

## Usage

The library logs with SLF4J only. The program chooses where to and how much:

| Logger | What |
|---|---|
| `com.metopsis.engine` | Jobs |
| `com.metopsis.core` | The library itself, such as warnings about a film |
| `com.metopsis.ffmpeg` | What FFmpeg and ffprobe write |

## Rules

- A job is logged at INFO when it starts, completes, is stopped or is cancelled, and at WARN when an attempt or the job fails or its output may be unusable. A submission and the wish to stop are DEBUG. Progress isn't logged.
- An unexpected problem of the library is an ERROR with its stack trace.
- FFmpeg's warnings and errors are DEBUG and the rest is TRACE. FFmpeg often warns about films that are fine, and a failure is told by the exception or the job anyway.
- The command line, and the exit code with the time, are DEBUG. Passwords and keys are hidden.
- The names of the loggers `com.metopsis.engine`, `com.metopsis.core` and `com.metopsis.ffmpeg`, and the key `metopsis.job`, don't change: users write them in their settings.
- Everything logged on the threads of a job has its number in SLF4J's MDC, as `metopsis.job`. That includes the lines of its `TaskSource` and its listeners. The values of the thread that submits a job aren't taken over.
- Without the engine, the threads of a run take over the MDC of the thread that started it.
- The jobs are logged by a listener like any other. So a slow log doesn't hold up the engine, and closing the engine waits up to 5 seconds until the last line is written. If the log hangs, the engine doesn't warn about that listener, because the warning would hang too.
- A logger or MDC that fails never changes how a job or run ends.
- The service of the CLI doesn't log jobs this way, because their names can be names of films.
