# Feature Specification: Job engine

**Feature**: `002-job-engine`

**Created**: 2026-12-23

**Status**: Built on 2026-12-23. `009-job-engine-for-java` extends it since 2026-12-24

**Input**: Owner: "I want it to have a menu where I can start, stop, check state jobs. it must be like a service." Chosen on 2026-12-23: "Job engine, then the CLI". This piece is `metopsis-engine`; the service and its menu come later.

## Usage

Add `metopsis-engine`. It brings `metopsis-core` with it.

**Run a job**

```java
try (JobEngine engine = JobEngine.create(FFmpeg.find())) {
    Job job = engine.submit("Holiday film", command);
    JobSnapshot end = job.await();
    System.out.println(end.name() + ": " + end.state());   // Holiday film: COMPLETED
}
```

`command` is an `FFmpegCommand` from core, for example:

```java
FFmpegCommand command = FFmpegCommand.of(
        Input.of(Path.of("holiday.mkv")),
        Output.of(Path.of("holiday.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC));
```

**Queue many, and see what went wrong**

Two run at once and the others wait their turn. `await` returns for every ending and never throws for a failed job, so look at the state.

```java
List<Job> jobs = commands.entrySet().stream()
        .map(entry -> engine.submit(entry.getKey(), entry.getValue()))
        .toList();

for (Job job : jobs) {
    JobSnapshot end = job.await();
    end.failure().ifPresent(failure -> System.out.println(end.name() + " failed: " + failure.message()));
}
```

**Follow all jobs**

```java
engine.addListener(job -> System.out.println(job.id() + " " + job.name() + " " + job.state()
        + job.progress().map(progress -> " at " + progress.time()).orElse("")));
```

**List, find and stop**

This is all that a menu needs.

```java
engine.snapshots().forEach(job -> System.out.println(job.id() + "  " + job.state() + "  " + job.name()));

engine.find(new JobId(7)).ifPresent(Job::stop);
engine.stopAll();
```

**Change the defaults**

```java
JobEngine engine = JobEngine.create(ffmpeg, EngineSettings.defaults().withMaxRunning(4));
```

## Public types

Thirteen types, all in `com.metopsis.engine`. Everything else is package-private. Signatures are in [contracts/public-api.md](contracts/public-api.md).

| Type | What it is |
| --- | --- |
| `JobEngine` | The entry point: takes jobs, runs them, lists them. Closing it ends them. |
| `Job` | A handle on one job: look at it, wait for it, stop it. |
| `JobRequest` | A job to submit: name, task and settings. |
| `TaskSource` | Makes the task of a job when its turn comes. |
| `JobPriority` | Which waiting job comes first: `LOW`, `NORMAL` or `HIGH`. |
| `JobKey` | The application's own identity of a job. |
| `JobId` | The number of a job, counted from 1 in each engine. |
| `JobState` | Where a job is, from `QUEUED` to one of five endings. |
| `JobSnapshot` | Everything about a job at one moment. Never changes. |
| `StopReason` | Why a job ended early: a stop was asked for, its time was up, the engine was closed, or its source withdrew it. |
| `JobFailure` | Why a job failed: a message that says what to do, and FFmpeg's exit code. |
| `EngineSettings` | How many jobs run at once, and how many finished ones are kept. |
| `JobListener` | Is told about every change. |

## Job states

| State | Meaning | Can become |
| --- | --- | --- |
| `QUEUED` | Waits for its turn, or for another attempt. | `RUNNING`, `CANCELLED`, `FAILED` |
| `RUNNING` | FFmpeg is working. | `QUEUED`, `STOPPING`, `COMPLETED`, `STOPPED`, `ABORTED`, `FAILED` |
| `STOPPING` | A stop was asked for; FFmpeg is finishing its files. | `STOPPED`, `ABORTED`, `COMPLETED`, `FAILED` |
| `COMPLETED` | FFmpeg did everything. | |
| `STOPPED` | Stopped early. The files are shorter, but playable. | |
| `ABORTED` | Stopped early, but the files weren't finished properly and may be unusable. | |
| `CANCELLED` | Stopped before it started, or between two attempts. | |
| `FAILED` | FFmpeg failed or could not be started. | |

`QUEUED` becomes `FAILED` when its task can't be made or FFmpeg can't be started, and `CANCELLED` when it is stopped, the engine is closed or the program is exiting. `RUNNING` becomes `QUEUED` when FFmpeg failed and the job is tried again. It becomes `STOPPED` or `ABORTED` directly when core stops FFmpeg itself, because the program is exiting. `STOPPING` becomes `COMPLETED` or `FAILED` when FFmpeg ended by itself just before the stop reached it.

## User Scenarios & Testing

### User Story 1 - Run jobs one after another (Priority: P1)

A developer hands over many commands and lets the engine run a few at a time.

**Why this priority**: It is what an engine is for.

**Independent Test**: Submit more jobs than may run at once, and check order, number running and endings.

**Acceptance Scenarios**:

1. **Given** two jobs may run at once, **When** five are submitted, **Then** never more than two run, they start in the order of submission, and all complete.
2. **Given** a command that fails, **When** its job ends, **Then** the state is `FAILED`, the failure has FFmpeg's reason and what to do, and the next job starts.
3. **Given** FFmpeg can't be started, **When** a job's turn comes, **Then** it becomes `FAILED` without ever being `RUNNING`, and the next job gets its turn.

### User Story 2 - Check on jobs (Priority: P2)

A developer shows a list of jobs and what each is doing.

**Why this priority**: The menu of the CLI service needs it.

**Independent Test**: List and find jobs in every state, and follow a job with a listener.

**Acceptance Scenarios**:

1. **Given** queued, running and finished jobs, **When** they are listed, **Then** each appears once, in the order of submission.
2. **Given** a listener, **When** a job runs, **Then** the listener gets its states in order and none is missing.
3. **Given** a listener that is slow, stuck or throws, **When** jobs run, **Then** they are not slowed down or changed.
4. **Given** 100 finished jobs are kept, **When** another one finishes, **Then** the one that finished first is no longer listed or found, and a handle on it still works.

### User Story 3 - Stop jobs (Priority: P3)

A developer stops one job, or all of them.

**Why this priority**: The menu needs it, and it is where a mistake leaves processes behind.

**Independent Test**: Stop jobs in every state, from several threads.

**Acceptance Scenarios**:

1. **Given** a running job, **When** it is stopped, **Then** it is `STOPPING` at once and `STOPPED` when FFmpeg has finished its files.
2. **Given** a queued job, **When** it is stopped, **Then** it is `CANCELLED` at once and FFmpeg never starts for it.
3. **Given** running and queued jobs, **When** all are stopped, **Then** no queued job starts in between.
4. **Given** a finished job, **When** it is stopped, **Then** nothing happens.

### User Story 4 - End cleanly (Priority: P4)

A program ends its engine and leaves nothing behind.

**Why this priority**: A stray FFmpeg keeps using the computer without anyone knowing.

**Independent Test**: Close an engine with running and queued jobs and check that no FFmpeg is left.

**Acceptance Scenarios**:

1. **Given** running and queued jobs, **When** the engine is closed, **Then** queued ones are `CANCELLED`, running ones are stopped, and `close` returns when every job has ended.
2. **Given** a closed engine, **When** a job is submitted, **Then** `IllegalStateException` says that the engine is closed.
3. **Given** a listener, **When** it closes the engine itself, **Then** the engine closes without waiting for that listener.
4. **Given** running and queued jobs, **When** the program exits without closing the engine, **Then** running ones are stopped by core, and queued ones are `CANCELLED`, not `FAILED`.

### Edge Cases

- Stopping a job at the moment it starts, or at the moment it ends.
- Several threads stopping, waiting for or closing at the same time.
- Submitting while another thread closes the engine.
- A thread that is interrupted while it waits for a job, or while it closes the engine.
- A listener that calls `submit`, `stop`, `await`, `removeListener` or `close`.
- `main` and a listener that close the engine at the same time.
- More than 1000 jobs that change at once, because all are stopped.
- Keeping no finished jobs at all.

## Requirements

### Functional Requirements

**Submitting and running**

- **FR-001**: An engine MUST be created with an `FFmpeg` and optional settings. It MUST NOT look for FFmpeg itself.
- **FR-002**: `submit` MUST return at once, except for the time it takes to start a process, and never wait for a row of failing starts or for a `TaskSource`. It MUST give the job the next number. It MUST refuse a key whose job hasn't ended, or whose source still works.
- **FR-003**: At most `maxRunning` jobs MUST have a turn at once, and the next turn MUST go to the highest priority, and among equals to the one submitted first. A running job is never interrupted for another. A job has its turn while its source works and while FFmpeg runs for it.
- **FR-004**: A finished state MUST only be visible once FFmpeg is gone and the job's turn is given to the next one. One exception: a job that is stopped while its source works is `CANCELLED` at once, and its turn is free when the source returns.
- **FR-005**: Whatever goes wrong in a job MUST end only that job, as `FAILED`, and MUST free its turn. A problem that core doesn't document MUST also be logged with its cause.
- **FR-028**: A source MUST be called when the turn of its job comes, on a thread of its own and without a lock. If it throws, the job is `FAILED`, or tried again if it has retries left; if it throws `CancellationException`, it is `CANCELLED` as `WITHDRAWN`.
- **FR-006**: The name of a job MUST NOT be blank. Two jobs may have the same name.
- **FR-029**: A time limit MUST count from the start of FFmpeg, and stop the job as `stop` does, with `TIME_LIMIT` as the reason.
- **FR-030**: With retries, a job MUST be tried again after its pause if FFmpeg failed or its source threw an exception. Not if a start was refused, after a stop or a time limit, or after a problem that core doesn't document. In the pause it is `QUEUED`, others have its turn, and it keeps its number and key. A file that was there before, or that somebody made meanwhile, MUST never be replaced.
- **FR-031**: A job with dependencies MUST get its turn only when all of them are `COMPLETED`. If one ends otherwise, the job MUST be `CANCELLED` with `DEPENDENCY`, and so must all that depend on it, in one step. `stopAll`, `close` and the exit of the program give all waiting jobs their own reason instead.
- **FR-032**: Jobs that have ended MUST NOT be held by those that needed them.
- **FR-033**: A job MUST tell its last 5 attempts at any time, each with its number, its log and why it failed. An attempt whose source failed or whose start was refused has no log. All is there before the end of the job is visible.

**States and snapshots**

- **FR-007**: Only the transitions in the table above MUST be possible. A finished state never changes.
- **FR-008**: How a job ended MUST come from core, never from a guess of the engine. Why it ended early comes from the engine: the first reason counts, and a job that completed or failed has none.
- **FR-009**: A snapshot MUST be immutable, with number, name, key, state, stop reason, dependencies and how they ended, number of failed attempts, latest progress, times, failure and errors.
- **FR-010**: A failure MUST be present exactly when the state is `FAILED`, or `QUEUED` after a failed attempt. Its message says what failed and what to do.
- **FR-011**: The errors MUST be the last ones that FFmpeg logged, for every ending. They are empty until the job ends, also between two attempts.

**Finding and waiting**

- **FR-012**: `snapshots` MUST list all jobs that aren't dropped, in the order of submission. `find` MUST be empty for a number or key that is unknown or dropped. If several jobs had the key, it finds the newest.
- **FR-013**: At most `keptFinished` finished jobs MUST be kept. The one that finished first is dropped first. Jobs that haven't finished are never dropped.
- **FR-014**: A `Job` MUST keep working after its job was dropped.
- **FR-015**: `await` MUST return the last snapshot for every ending. An interrupt ends only the waiting. With a limit, `await` MUST return empty if the job hasn't ended by then, and the job goes on. The source of the job MUST NOT wait for it.

**Listening**

- **FR-016**: A listener MUST get every change of state of all jobs, in the order in which they happened, from the moment it was added. Submitting counts as a change: it is reported as `QUEUED`, even if the job starts at once.
- **FR-017**: A slow listener MUST miss only progress: for each job, newer progress replaces older progress that waits.
- **FR-018**: A listener MUST NOT slow down jobs, the engine or other listeners. If it throws, the first exception is logged and it stays.
- **FR-019**: A stuck listener MUST NOT fill the memory. If more than 1000 changes wait and its current call has taken longer than 10 seconds, it MUST be removed with a logged warning. Many changes alone are no reason: stopping 2000 queued jobs makes 2000 at once. A listener that closes the engine is not stuck, however long that takes.
- **FR-027**: After `removeListener` has returned, or `close` has given up waiting, no new call to that listener MUST begin. A call in progress may finish.
- **FR-020**: Adding a listener twice, or removing one that was never added, MUST be an error that says to keep the object that was added. Removing one that the engine has removed does nothing.

**Stopping and closing**

- **FR-021**: `stop` and `stopAll` MUST NOT wait for a job to end, and do nothing to finished jobs. Like every method, they may have to wait while another job is being started. `stopAll` MUST NOT let a queued job start. The engine accepts new jobs afterwards.
- **FR-022**: `close` MUST cancel queued jobs, stop running ones together, interrupt sources that work, and return when all have ended, all sources have returned and no FFmpeg that core can prove to be its own is left (FR-024 of `001-run-ffmpeg`). If interrupted, it MUST finish and keep the interrupt.
- **FR-023**: Every call of `close` MUST then wait up to 5 seconds for listeners to get the last changes. It MUST NOT wait for a listener that is itself inside `close`.
- **FR-024**: After closing, `submit` and `addListener` MUST throw. Everything else keeps working, and stopping does nothing. A second `close` also returns only when all jobs have ended. In a source of the engine, `close` MUST throw.
- **FR-025**: The engine MUST end processes only through `FFmpegRun` of core. Its code MUST NOT use Java's classes for processes.
- **FR-026**: An engine MUST NOT keep the program running, not even while a timer waits. That jobs end with the program MUST be documented.

## Success Criteria

- **SC-001**: The first usage example is complete with five lines inside `main`, not counting the command.
- **SC-002**: With 1000 short jobs from several threads, every job ends exactly once, and never more run than allowed.
- **SC-003**: Each concurrency test passes 100 times in a row. Tests of the time limits use short ones.
- **SC-004**: After every test with real FFmpeg, no FFmpeg is left.
- **SC-005**: The engine needs no library besides core and what core brings.

## Acceptance criteria for this piece

- [x] The five usage examples compile and run.
- [x] Every requirement has at least one test that can fail.
- [x] `mvnw verify` passes with and without FFmpeg installed.
- [x] There are no more public types than in the table, each with Javadoc.
- [x] No class does more than one of: public entry point, job state and queue, running one job, listeners.
- [x] No magic strings or numbers in the main code.

## Decisions

The reviewer made these on 2026-12-23. The owner can overrule each one.

1. **A handle for each job**: `submit` returns a `Job`. If everything went by number, someone who submits 500 short jobs and then waits for the first could find it already dropped.
2. **Numbers from 1 as ids**, in a type of their own. A menu user types "stop 7"; a UUID would make that unusable. They start at 1 again in each engine.
3. **Eight states.** `STOPPING`, because FFmpeg can take 10 seconds to finish and the menu must show that the request arrived. `STOPPED` and `ABORTED` apart, because one file is playable and the other may not be. `CANCELLED`, because FFmpeg wasn't running for it.
4. **`await` returns for every ending**, unlike in core, which throws for a failure. Two of the endings have no exception in core. The consequence: whoever ignores the state takes a failure for a success, so the documentation starts with that.
5. **A failure is text and an exit code**, not an exception. A snapshot must not change and must be easy to send to the menu later.
6. **FFmpeg's errors appear when a job has ended**, because core only gives them then, and the owner accepted core as it is. A job that runs for days, such as a live stream, shows none until then. A small addition to core's `FFmpegRun` would change that; it is up to the owner.
7. **Settings in one immutable type** that the engine keeps as it is. Two jobs at once: encoders already use all cores, but with one, a three-hour job would hold up a two-second one. 100 finished jobs: about what a person reads in a menu.
8. **Listeners for the whole engine only.** For one job, compare the number. Each listener has its own thread and queue. The review of this spec changed one ruling: 1000 waiting changes alone would also remove a healthy listener, so its current call must be stuck as well.
9. **Closing stops the work.** Whoever wants to finish it first waits for the jobs and then closes. A second way comes when the CLI needs it.
10. **Jobs live in memory only.** When the CLI service is restarted, its list is empty: waiting jobs are gone, running ones were stopped, and numbers start at 1. FFmpeg can't resume a conversion anyway. Keeping them would need a file format, a place, a way to store commands, and rules for jobs that were cut off. If it is wanted, it belongs to the CLI.
11. **A package-private interface between engine and core**, so that tests can use a fake. Races can't be tested reliably with a real FFmpeg, and principle III asks for such tests; the fake is the second use that principle V asks for.
12. **One lock around all state**, and a virtual thread for each running job and each listener. The rules are in [plan.md](plan.md).

13. **The list is called `snapshots`**, because it holds snapshots, while `find` gives a `Job`. This came from the review of this spec, as did what happens to queued jobs when the program exits, and to a listener that closes the engine.

**Left out**, because nothing needs it now: tasks other than FFmpeg, listeners for one job, stopping with another grace period, closing after the work is done and keeping jobs across a restart.
