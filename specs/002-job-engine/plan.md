# Implementation Plan: Job engine

**Feature**: `002-job-engine` | **Date**: 2026-12-23 | **Spec**: [spec.md](./spec.md)

## Summary

`metopsis-engine` runs `FFmpegCommand`s as jobs, a few at a time. One class holds all job state behind one lock. Running a job, telling listeners and talking to core are separate classes that know nothing of the queue.

## Constitution check

| Principle | Result |
| --- | --- |
| I. Easy integration first | Pass. One dependency, one entry point, five lines. |
| II. Immutable data and sealed types | Pass. Snapshots are records; how a run ended is a sealed type. |
| III. Behaviour changes come with tests | Pass. A fake run makes every race repeatable. |
| V. No abstraction without a second use | Pass, with a note: the second use of the `Runner` and `Timers` interfaces is the fake in the tests. |
| VI. No hidden global state | Pass. The `FFmpeg` and the settings are passed in; numbers are counted per engine. |
| VII. Errors say what to do | Pass. Failures carry core's advice. |
| IX. No magic strings or numbers | Pass. States are an enum; limits are named constants. |

IV doesn't apply: the engine builds no arguments. VIII: the owner sees the finished engine before the CLI starts.

## Internal design

```text
JobEngine            public methods, nothing else
  └─ JobTable        all jobs, the queue, the lock; decides who runs next
       ├─ Job            the public handle on one job: its state, and who waits for it
       ├─ Dependencies   which jobs wait for which others
       ├─ Preparation    calls the source of one job, on a thread of its own
       ├─ Timers         interface: calls something later. ThreadTimers has one thread for the engine
       ├─ JobWorker      waits for one run to end and reports it, on a thread of its own
       ├─ Listeners      all listeners
       │    └─ ListenerQueue   one listener: its changes and its thread
       └─ Runner         interface: starts a command
            └─ FFmpegRunner    the only class that touches FFmpeg, FFmpegRun and core's exceptions
```

`Runner.start` returns a sealed `RunStart`: `Started` with an `ActiveRun`, `NotStarted` with a `JobFailure`, or `Exiting` if the program is already exiting. An `ActiveRun` has `stop`, `log`, `process`, and `awaitEnd`, which also closes it. `awaitEnd` returns a sealed `RunEnd`: `Ended` with core's `RunResult`, or `Failed` with a `JobFailure` and the errors. The fake can't throw core's exception, whose constructor isn't public, and the engine doesn't need it.

## Rules for concurrency

One lock guards the queue and every job. Each listener's queue has a small lock of its own, which is never held while the listener is called, or while waiting for the big one. Each running job, each source that works and each listener has a virtual thread, and so have the timers of an engine.

1. A job is `RUNNING` or `STOPPING` from the start of its run until its finished state is set. Together with the jobs whose source works, there are at most `maxRunning` of them.
2. FFmpeg is started inside the lock. So a stop comes either before the start, and the job is `CANCELLED`, or after it, and reaches the run. The cost: other calls wait while a start takes place, usually tens of milliseconds.
3. The next job is always the one with the highest priority, and among equals the oldest.
4. A running job gets its finished state once, from its own thread, from what core said.
5. That thread waits for the end, closes the run, and only then takes the lock. So a finished job has no process, and its last progress came before.
6. The lock is never held while waiting for a run, closing one, or calling a listener.
7. Setting the finished state, dropping old jobs and one attempt to start the next happen without letting go of the lock. If that attempt fails, the lock is free before the next attempt. `stopAll` and `close` empty the queue and ask all runs to stop in one go, so no job starts in between. `close` marks the engine as closed in the same go, so no job can be submitted in between.
8. Progress takes the lock, and is ignored for a finished job.
9. Changes are queued for listeners inside the big lock, so their order is the order in which they happened.
10. If the program is exiting, the engine marks itself as closed and cancels the whole queue. It learns that from a start, and asks before it calls a source, after that has returned, and when a run has ended. Core stops the jobs that run.
11. Every `close` first waits for all jobs to end, then for the listeners, each at most 5 seconds in total. It skips listeners whose own thread is inside `close`, also if they enter it later.
12. A source is called without the lock. `close` interrupts it once, under the lock, and waits for it without. When it has returned, the job is looked at again under the lock.
13. All jobs without a turn are cancelled from the newest to the oldest. What depends on a job is always newer, so each gets the reason of the call. A failure is passed on in a loop, not by recursion.
14. A timer takes the lock and looks whether what it was set for is still there. So one that comes too late does nothing.

Accepted limit: if the Java program is so short of memory that it can't start the virtual thread of a job, that job never ends.

Checked in core, because rule 2 depends on it: a start never waits for a listener, and `stop` returns at once. Only a start that failed waits for the progress thread, which then has nothing to do and ends.

## Testing

- **With a fake `Runner`**: everything about order, states, races, listeners and closing. The fake keeps core's contract: a stop after the end does nothing, and a run that was stopped and ends properly is `STOPPED`. It runs no process.
- **With real FFmpeg**, skipped if there is none: a job that completes, one that fails, one that is stopped, closing with jobs running, the usage examples. After each, no child process of the test may be left; the tests only look and never end a process. A program of its own checks what happens when a program exits with jobs waiting.
- **Races** run 100 times in each build. Time limits can be set by tests.

## Steps

1. The values: `JobId`, `JobState`, `JobSnapshot`, `JobFailure`, `EngineSettings`.
2. The engine with a fake: submit, queue, run, list, find, wait, drop, stop, stop all, close.
3. Listeners.
4. The connection to core, tests with real FFmpeg, the examples, README.

Each step has tests, a review and one commit.
