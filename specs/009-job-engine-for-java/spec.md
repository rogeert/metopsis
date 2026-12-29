# Feature Specification: Jobs for Java Applications

**Feature**: `009-job-engine-for-java`

**Created**: 2026-12-24

**Status**: Chosen by the owner on 2026-12-24, with "more job control: priorities, retries, time limits and waiting with a limit". Extended the same day with dependencies and logs. Being built.

**Input**: Owner: "The CLI is just a testing bench, I am glad it works well but it is not that important. The goal is to have a good java ffmpeg wrapper library that allows to create jobs ecc." Later: "I want to be able to create jobs in details and run it, then I want to be able to see its progress, logs and dependencies. Are dependencies implemented yet?" They were not; the old project had them. This piece changes `metopsis-engine` and `metopsis-core`.

## The problem

An application with a database wants its jobs to survive a restart. The engine keeps jobs in memory only, so the application must build the rest itself. The showcase did, and shows what is missing:

| What the application needs | What the showcase had to do |
| --- | --- |
| Find a job by its own number | It uses the number as the job's name, and searches all snapshots to stop one |
| Know if a user stopped a job, or the end of the program | It has a flag of its own. The flag can come too late, and then waiting jobs are lost |
| Save "running" before FFmpeg starts | It can't. The engine reports the start only afterwards, so a crash in between submits the job a second time |
| Make the command when its turn comes | It can't. It plans at submission, and must plan again after a restart |

The CLI solved the last two by keeping a queue of its own outside the engine.

## The calling code

### A simple job

Nothing changes:

```java
Job job = engine.submit("Holiday film", command);
```

### A job with settings

Everything but the name and the task is optional.

```java
Job job = engine.submit(JobRequest.of("Holiday film", command)
        .withPriority(JobPriority.HIGH)
        .withRetries(3, Duration.ofMinutes(1))
        .withTimeLimit(Duration.ofHours(2)));
```

### Wait with a limit

```java
job.await(Duration.ofMinutes(5)).ifPresentOrElse(
        end -> System.out.println(end.state()),
        () -> System.out.println("Still going."));
```

### A job after another

```java
Job film = engine.submit("Film", command);

Job pictures = engine.submit(JobRequest.of("Pictures", () -> picturesOf(ffmpeg.probe(target)))
        .withDependencies(film));

pictures.await().brokenDependency().ifPresent(other ->
        System.out.println("Not run, because " + other.name() + " is " + other.end().orElseThrow()));
```

A source is only needed if the command must know a file that the first job makes.

### The log of a job

```java
for (JobAttempt attempt : job.attempts()) {
    System.out.println("Attempt " + attempt.number());
    attempt.log().ifPresent(System.out::println);   // the command line, then each line
}
```

### With your own storage

`table` is the application's own storage. Any kind will do.

```java
try (JobEngine engine = JobEngine.create(FFmpeg.find())) {
    engine.addListener(job -> {
        if (job.state().isFinished() && !job.stopReason().equals(Optional.of(StopReason.ENGINE_CLOSED))) {
            job.key().ifPresent(key -> table.ended(key.value(), job.state()));
        }
    });

    table.add("film-7");   // waiting

    Job job = engine.submit(JobRequest.of("Holiday film", () -> {
                table.started("film-7");   // only if it still waits; otherwise it throws CancellationException
                return command;
            })
            .withKey(new JobKey("film-7")));

    job.await();
}
```

`engine.find(new JobKey("film-7")).ifPresent(Job::stop)` stops it.

If the program ends just after `started`, the row says running although FFmpeg never ran. The example for Spring Boot shows how to put it back.

### Spring Boot with JPA

`rows` is a Spring Data repository. `move(id, from, to)` changes the state only if it is still `from`. `begin(id)` changes it to `RUNNING` from `WAITING` or, for another attempt, from `RUNNING`. Both return the number of changed rows.

```java
@Service
class FilmJobs {

    // rows, ffmpeg, engine and events come with the constructor

    @Transactional
    UUID add(Path film, Path target) {
        FilmJob job = rows.save(new FilmJob(film, target));   // WAITING
        events.publishEvent(new Added(job.id()));
        return job.id();
    }

    @TransactionalEventListener   // after the commit
    void added(Added event) {
        submit(event.id());
    }

    void submit(UUID id) {
        engine.submit(JobRequest.of("Sound of film " + id, () -> begin(id))
                .withKey(keyOf(id))
                .withRetries(3, Duration.ofMinutes(1)));
    }

    private FFmpegTask begin(UUID id) throws InterruptedException {
        FilmJob job = rows.findById(id).orElseThrow();
        FFmpegTask task = Recipes.audioOnly(ffmpeg.probe(job.film()), job.target());
        if (rows.begin(id) == 0) {   // last, just before FFmpeg
            throw new CancellationException("Job " + id + " no longer waits.");
        }
        return task;
    }

    void stop(UUID id) {
        rows.move(id, WAITING, CANCELLED);   // first, so that it can't come back
        engine.find(keyOf(id)).ifPresent(Job::stop);
    }

    static JobKey keyOf(UUID id) {
        return new JobKey(id.toString());
    }
}
```

What the engine reports:

```java
@Component
class FilmJobRecorder implements JobListener {

    @Override
    public void changed(JobSnapshot job) {
        if (job.state().isFinished()) {
            job.key().map(key -> UUID.fromString(key.value())).ifPresent(id -> ended(id, job));
        }
    }

    private void ended(UUID id, JobSnapshot job) {
        switch (job.stopReason().orElse(null)) {
            case WITHDRAWN -> {}   // the row already says why
            case ENGINE_CLOSED -> {
                if (job.state() == JobState.CANCELLED) {
                    rows.move(id, RUNNING, WAITING);   // goes on after the next start
                }
            }
            case null, default ->
                rows.end(id, RowState.of(job.state()), job.failure().map(JobFailure::message).orElse(null));
        }
    }
}
```

After a start, an `ApplicationRunner` marks rows that say running or stopping as interrupted, and submits the waiting ones in their old order. The web server already takes new jobs by then. So the old rows are noted before it starts, and only those are touched. They are touched last, because a start can still fail, for example if the port is taken.

## What is new

| New | What it is |
| --- | --- |
| `JobRequest` | A job to submit: `of(name, task)` or `of(name, source)`, and `withKey`, `withPriority`, `withRetries`, `withTimeLimit`, `withDependencies`. Never changes |
| `JobKey(String value)` | The application's own identity of a job. Not blank |
| `TaskSource` | One method, `FFmpegTask prepare() throws Exception`. Called when the job's turn comes |
| `JobPriority` | `LOW`, `NORMAL`, `HIGH` |
| `StopReason` | `REQUESTED`, `TIME_LIMIT`, `ENGINE_CLOSED`, `WITHDRAWN`, `DEPENDENCY` |
| `engine.submit(JobRequest)` | `submit(name, task)` is short for it |
| `engine.find(JobKey)` | The job with this key; the newest if it was used again. Empty if there is none, or it is no longer kept |
| `job.await(Duration)` | `Optional<JobSnapshot>`: how the job ended, or empty if it hasn't by then |
| `snapshot.key()`, `stopReason()`, `failedAttempts()` | |
| `JobDependency` | A job that another needs: id, name, key, and how it ended |
| `snapshot.dependencies()`, `brokenDependency()` | The second is present exactly if the reason is `DEPENDENCY` |
| `job.attempts()`, `JobAttempt` | Number, log and failure of each attempt |
| `FFmpegRun.log()`, `RunLog`, `LogLine` in core | The command line and what FFmpeg wrote, also while it runs |
| `FFmpegTask.deleteOutputOnFailure()` in core | The same task, but a failed run deletes the files that it has provably made |

The engine has 15 public types then, instead of 8.

## Behaviour

**The turn of a job with a source**

1. The job leaves the queue and takes its turn. It is still `QUEUED`.
2. The source runs on a thread of its own, without a lock of the engine. A slow database holds up this turn, not the engine.
3. The engine looks whether the job was stopped meanwhile. If not, FFmpeg starts and the job is `RUNNING`.

- Turns are given in the order of submission. Two sources that work at the same time can finish in either order.
- If the source throws an exception, the attempt has failed: the job is tried again if it may be, and is `FAILED` otherwise. The cause is in the log, and FFmpeg never starts.
- If it throws `CancellationException`, the job no longer waits: it is `CANCELLED` with `WITHDRAWN`, and never tried again. An `Error`, or null as the task, is a mistake in the program: `FAILED`, and never tried again.
- `stop` while the source works: the job is `CANCELLED` at once. The source isn't interrupted, and the turn is free when it returns.
- `close` while a source works: the source is interrupted, and `close` waits for it, because it may use a database that is closed next. That is also so for the source of a job that was stopped before. The job becomes `CANCELLED`, not `FAILED`, and only when its source has returned, so that the report comes after everything that the source saved.
- The program exits while a source works, without `close`: the source isn't interrupted. Whatever it returns or throws, the job becomes `CANCELLED` with `ENGINE_CLOSED`, not `FAILED`. Core refuses to run anything then, so the source usually fails. The engine checks by itself whether that was the reason.
- `close` inside a source, or waiting there for its own job, throws `IllegalStateException`, because it would wait for itself for ever.

**Keys**

- A key is taken until its job has ended and its source has returned. Until then, a second job with it is refused with `IllegalArgumentException`.
- To run something again, an application makes a new row with a new key. Otherwise a late report of the first run could change the second. The showcase does so already.
- `JobId` stays as it is: a number for people and logs, from 1 in each engine.

**Why a job ended early**

- `stopReason` is present exactly for `STOPPING`, `STOPPED`, `ABORTED` and `CANCELLED`. `COMPLETED` and `FAILED` have none, also if the job was `STOPPING` just before.
- `REQUESTED` is `stop` or `stopAll`. `ENGINE_CLOSED` is `close` or the end of the program.
- The first reason stays. A job that a user stopped before the close counts as stopped by the user.

**Priority**

- The highest priority comes first, and among equals the job that was submitted first. Without priorities, the order is the one of submission, as before.
- A job of low priority waits as long as others of a higher one come, if need be for ever.
- A job that has its turn is never interrupted for another.

**Time limit**

- It counts from the start of FFmpeg, for each attempt. Waiting and the source don't count. For a limit on everything, use `await(limit)` and then `stop()`.
- It stops the job as `stop()` does. The job ends as `STOPPED` or `ABORTED` with `TIME_LIMIT`, so "record for two hours" ends with a playable file.
- It is never tried again: that would delete the playable file.

**Retries**

- `withRetries(3, Duration.ofMinutes(1))` means up to four attempts, one minute apart.
- Tried again: FFmpeg ran and failed, or the source threw an exception. Never: a refused start, such as an output that exists; a job that was stopped, reached its time limit or was withdrawn; a signal, because somebody else stopped FFmpeg and core keeps its files; a closed engine; an unexpected problem.
- In the pause the job is `QUEUED`, and others get its turn. Then it queues with its old number. Its snapshot has `failedAttempts` and the last `failure`; `startedAt`, `progress` and `errors` are empty again, because they belong to one attempt.
- The source is asked again for each attempt. A fixed task is used again.
- `stop` and `close` cancel a job in its pause at once. The key stays taken.

**Files between attempts**

A failed attempt cleans up after itself before the next one starts. That one goes through the same check as the first, and never replaces a file. So a file that somebody makes meanwhile is safe: the job fails instead.

Core deletes a file of a command only if all of this is true:

1. `overwrite()` was not called.
2. The run failed by itself. A run that was stopped keeps its files, also if a signal from somebody else did it (exit code 255, and FFmpeg says so in its log).
3. FFmpeg had reported progress. It opens all outputs before that, and `-n` lets it open a file only if there was none. So the file is its own.
4. It is a single file that FFmpeg protects: not a series, playlist, segment or picture, and no doubtful output of a raw command.
5. It is a regular file, not a link.
6. It is the same file as at the first progress, where the system can tell. Windows can't.

An HLS package without `overwrite()` started in an empty folder and kept it locked, so its own files are deleted, and nothing if anything else is in there. With `overwrite()`, nothing is deleted: the next attempt replaces, as the caller allowed.

If a file can't be proven to be the job's own, it stays, the next start is refused, and the job is `FAILED` with both reasons. The last attempt keeps its partial file, as before.

FFmpeg 9.1 reports success if a connection breaks in the middle, so such a job is `COMPLETED` with errors. `command.option("-xerror")` makes it a failure, which can be tried again; it also makes FFmpeg fail on damaged films, although 6.1 can still report success if a film can't be decoded.

**Dependencies**

- A job gets its turn only when all jobs it depends on are `COMPLETED`, with or without errors in the film. Until then it is `QUEUED`, and its snapshot shows which have ended.
- If one ends in any other way, the job is `CANCELLED` with `DEPENDENCY`, and so is what depends on it. Each names the job it needed itself. That is also so for a job that ended as `STOPPED` because of its time limit: to record for a set time and go on, use `Output.duration`.
- They are given as `Job`, so only submitted jobs can be named, and a circle can't be written. A job of another engine is refused with `IllegalArgumentException`.
- One that has completed already counts as done, also if the engine no longer keeps it. If it ended otherwise, `submit` returns, and the job is reported as `QUEUED` and then `CANCELLED`.
- A job that becomes free queues with its old number. A priority isn't passed on. A pause between attempts is not an end. A time limit doesn't count the waiting.
- `stopAll`, `close` and the exit of the program give `REQUESTED` or `ENGINE_CLOSED` to all jobs that wait, never `DEPENDENCY`. Otherwise an application would save them as cancelled, and they would be lost after a restart.
- `keptFinished` stays a hard limit. Handles don't hold the jobs that they needed.
- After a restart, the application submits its waiting rows again, first those that others need.
- A source must not wait for a job that waits for it, or that needs its turn: that lasts for ever.

**The log**

- `attempts()` works at any time, also after the engine dropped the job. It is complete before the end of the job is visible.
- A log has the command line and FFmpeg's lines with number, time and level. The first 100 and the last 400 lines of a run stay, each up to 1,000 characters, and the last 5 attempts. A gap in the numbers shows what is missing.
- FFmpeg runs with `level+info`. `errors()` can miss an error that FFmpeg writes into the middle of an info line (see spec 001, Assumptions). In SLF4J, info lines go to `TRACE`.
- An attempt whose source failed or whose start was refused has a failure and no log. A job that never tried anything has no attempts.
- Listeners get no lines. For a live view, ask once a second; at the end, save `attempts()`.
- Logins and all values after `?` in addresses, and the values of options that take a secret, such as `-headers` and `-passphrase`, are replaced by `***` in logs, errors, failure messages and SLF4J. Other secrets are not, such as a key in a path. `FFmpegFailedException.commandLine()` and `arguments()` stay exact.

**When saving fails**

| Where | What happens |
| --- | --- |
| Before submitting | The application's own error. The engine knows nothing of the job |
| In the source | The attempt fails, and FFmpeg never starts. If this can't be saved either, the row still says waiting, and goes on after the next start |
| At the end | The row still says running, and is interrupted after the next start. That is safe, but until then the row is wrong |

The engine logs only the first failure of a listener, so a recorder should log its own.

**Traps that the documentation must name**

- The recorder never writes `QUEUED`. That report can be late, and would overwrite the "running" that the source has just saved. Progress and `STOPPING` may be saved, but only into a row that already runs.
- The source changes only a row that still waits, or that runs if the job has retries. Otherwise a job that was stopped meanwhile says running.
- `end` changes only rows that haven't ended: waiting, running or stopping. Otherwise the failure of a refused start overwrites "cancelled".
- Submit after the commit. Inside the transaction, the source would not see the row.

## Decisions

All by the reviewer on 2026-12-24.

| # | Question | Ruling | Reason |
| --- | --- | --- | --- |
| 1 | Who saves? | The application. No storage interface, and no file of the engine. | The application already has rows, transactions and queries. A second truth beside them needs rules that no single interface fits. |
| 2 | What is saved for the work? | What the user asked for, in the application's form. | Both applications do that already. A saved command would hold an old look at the film, and make a file format of core's classes. |
| 3 | "Started" before the start | The source of the task. | It runs without a lock, so nothing can block. This was the objection in decision 6 of spec 006. |
| 4 | Is `INTERRUPTED` a state of the engine? | No. | An engine without storage can never report it. |
| 5 | Identity | A key of the application beside the number. A type of its own. | With two texts in a row, swapping key and name would compile. |
| 6 | Transactions | Submit after the commit. | The starter can't do it, because it may not depend on Spring's transactions. |
| 7 | Several instances on one database | Not covered, and the documentation says so. | The recovery and the reports of one would change the rows of the other. A running job could be shown as failed or interrupted, or start twice. |
| 8 | The starter | Only documentation. | It already connects every `JobListener` before the web server starts. |
| 9 | The showcase | Moves to it. | It loses the flag, the misused name and the search. It still looks at the film at submission, for a free name, the length and an early refusal. Only the command is made at its turn. |
| 10 | The CLI | Could move, but stays. | About 80 of 725 lines would go. It works, and it is only the test bench. |

The second half, "more job control", by the reviewer on the same day:

| # | Question | Ruling | Reason |
| --- | --- | --- | --- |
| 11 | How are the settings of a job given? | One immutable class, `JobRequest`. `submit(name, task)` stays. | A row of overloads would grow with every setting. A record would publish a constructor with seven values. |
| 12 | Priority: number or enum? | Enum with three values. No ageing. | "Is 1 high or low?" doesn't come up. Ageing needs a number that nobody can explain. |
| 13 | Does a job keep its turn between attempts? | No. | Two dead servers would block an engine that runs two jobs. |
| 14 | A state for the pause? | No, `QUEUED` with `failedAttempts`. | It waits, and nothing runs. |
| 15 | How does a source say "no longer"? | `CancellationException`. | It is in the JDK, so no new type. |
| 16 | Who cleans up after a failed attempt? | Core, before the end is reported. | Only core knows the outputs and the folder of a package, and holds its lock. Nothing has to be remembered during the pause. |
| 17 | What does a time limit count, and how does it end? | One run of FFmpeg. `STOPPED`, not `FAILED`. | A recording with a limit is a success. |
| 18 | What does waiting with a limit return? | An empty `Optional`. | A snapshot of a running job could be taken for an end. |
| 19 | A boolean for each reason? | One `StopReason`. | A `switch` shows a missing case. |
| 20 | Settings in the starter? | None. | Retries belong to one kind of job. A property would silently change every `submit`. |
| 21 | Timers | One virtual thread per engine, behind an interface of the package. | Tests can let the time come by hand, so every race can be forced without sleeping. |

Dependencies and logs, by the reviewer on the same day:

| # | Question | Ruling | Reason |
| --- | --- | --- | --- |
| 22 | What does a job depend on: handle, key or number? | `Job`. | A circle or an unknown name can't be written, and a handle works after its job was dropped. |
| 23 | A state for waiting, or for "skipped"? | No: `QUEUED`, and `CANCELLED` with `DEPENDENCY`. | `CANCELLED` already means that nothing was started. Only the reason is new. |
| 24 | Does a stopped job count as done? | No, only `COMPLETED`. | A shorter file must not silently go into the next step. |
| 25 | Throw if a dependency has failed already? | No. | The caller can't know in time. |
| 26 | Where is the log? | In `Job`, for each attempt. | In the snapshot, every list and every report of progress would carry it. |
| 27 | Which lines stay? | The first 100 and the last 400. | The start names inputs, tracks and encoders. An HLS run writes a line for each segment. |
| 28 | Lines for listeners? | No. | They would fill the queues or be lost. |
| 29 | A setting for the level? | No, always info. | A normal run writes 56 lines instead of none, which costs nothing notable. |
| 30 | Secrets | Hidden in one place in core. | FFmpeg prints addresses with their tokens, also those that it finds in a playlist. |

## Races

All is decided under the one lock of the engine, so one is always first:

- **A reason to stop, and a start**: the reason is kept until the start has returned, see decision 1 of spec 020.
- **Two reasons to stop** (stop, close, exit, time limit): the first gives the reason. The others find a job that is stopping, and do nothing.
- **A reason to stop, and an attempt that fails**: if the stop is first, the job is `STOPPING`, becomes `FAILED` and isn't tried again. If the failure is first, the job is in its pause, and is cancelled there.
- **A reason to stop, and a pause that ends**: if the stop is first, the job is cancelled, and the timer finds nothing. Otherwise the job is queued or runs, and is stopped as such.
- **The exit of the program, and a start**: core refuses it. This job, the queue and all pauses are cancelled.
- **A dependency that ends, and a submission, a stop or a close**: whichever is first decides. The job ends once, and is queued once.
- **A timer that comes too late**: it looks whether its own pause or run is still there, and does nothing otherwise.

## Left out

| Wish | Why |
| --- | --- |
| `CompletableFuture` | A virtual thread with `await()` does it |
| Listener for one job | Compare the key |
| Percentage | Added in 1.1 as `Progress.percent()`, see spec 020 |
| A growing pause, a time limit for a source, another priority after submission | Nobody needs them |
| Going on in the middle of a film | FFmpeg can't |

## Limits

- A source that ignores the interrupt holds up `close`, for example a database driver without a time limit.
- A cancelled job can hold its turn while its source finishes: up to about 40 seconds if that asks the graphics card.
- A stop in the same moment as the end of the application can be lost. The job then goes on after the next start, or shows as interrupted.
- A crash between saving "running" and the start of FFmpeg shows as interrupted, never as a second start.
- If a stop comes just as an attempt fails, its partial file may be deleted already, although no other attempt follows.
- FFmpeg looks for a file and then makes it, and core deletes it a moment after the end. Somebody else's file that appears in exactly those moments isn't safe.
- If the program exits without `close` while jobs are only in their pause and none runs, nothing tells the engine, and they stay `QUEUED`.
- If the application is killed, its FFmpeg goes on. `Job.process()` helps to find it, but the example doesn't cover it.
- With Ctrl+C or when Linux shuts down, FFmpeg, or the ffprobe of a source, can be told before Java is. The job then shows as failed, and what depends on it as cancelled for good. A job with an attempt left shows as cancelled, or still as queued.

## Pieces

Each is reviewed on its own:

1. Showcase: close the gap after its start, in which a new job was marked as interrupted while it ran, or started twice. Done on 2026-12-24.
2. Engine: `StopReason`.
3. Engine: `JobRequest`, `JobKey` and `TaskSource`.
4. Engine: priority, and waiting with a limit.
5. Engine: time limit.
6. Core: `deleteOutputOnFailure()`.
7. Engine: retries.
8. Core: hide logins and tokens.
9. Core: `RunLog`, and `level+info`.
10. Engine: dependencies.
11. Engine: `attempts()`.
12. The showcase moves to it.
13. Documentation, by the work on the website.

Pieces 2 to 11 also change specs 001 and 002 and their contracts.

## Answers

By the owner and the coordinator of the project on 2026-12-24: it is the next piece; more public types are fine; one running application per database is an acceptable limit; the CLI stays as it is.
