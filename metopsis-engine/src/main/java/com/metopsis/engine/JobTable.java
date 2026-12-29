package com.metopsis.engine;

import com.metopsis.core.FFmpegProcess;
import com.metopsis.core.FFmpegTask;
import com.metopsis.core.Progress;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Queue;
import java.util.TreeSet;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * All jobs of an engine and the queue. Decides what runs next.
 *
 * <p>One lock guards everything. It is never held for long: sources, starts and the wait for the end of a run each happen
 * on the thread of the job. A stop that comes during a start is kept until that has returned.
 */
final class JobTable {

    private static final Comparator<Job> NEXT_FIRST = Comparator
            .comparing((Job job) -> job.request().priority(), Comparator.reverseOrder())
            .thenComparing(job -> job.id().value());

    /**
     * Those that share a number of turns.
     *
     * @param queue the next one first
     */
    private record Lane(int turns, NavigableSet<Job> queue) {

        Lane(int turns) {
            this(turns, new TreeSet<>(NEXT_FIRST));
        }
    }

    /** What happens to a job while its FFmpeg is being started. */
    private static final class Starting {

        private Optional<StopReason> stop = Optional.empty();
        private Optional<Progress> progress = Optional.empty();

        /** The first reason counts. */
        void stop(StopReason reason) {
            stop = stop.or(() -> Optional.of(reason));
        }
    }

    /** @param limit stops it after a while */
    private record Running(ActiveRun run, Optional<Timers.Timer> limit) {}

    private final Runner runner;
    private final Timers timers;
    private final EngineSettings settings;
    private final Listeners listeners;

    private final Lock lock = new ReentrantLock();

    private final Lane usualLane;

    /** For jobs that use the graphics card; the usual one if they have no limit of their own. */
    private final Lane cardLane;

    // Everything below is guarded by the lock, and so is what a job holds.

    /** The jobs that are listed, in the order of submission. */
    private final Map<JobId, Job> jobs = new LinkedHashMap<>();

    /** The jobs that wait for others. They are neither in the queue nor have a turn. */
    private final Dependencies dependencies = new Dependencies();

    /** The jobs that wait for the time of their next attempt. They have no turn. */
    private final Map<Job, Timers.Timer> pausing = new LinkedHashMap<>();

    /** The jobs whose source works, also if they were stopped meanwhile. They have their turn, like those that run. */
    private final Map<Job, Preparation> preparing = new LinkedHashMap<>();

    /** The jobs whose FFmpeg is being started. They have their turn, but are still queued for everybody else. */
    private final Map<Job, Starting> starting = new LinkedHashMap<>();

    private final Map<Job, Running> running = new LinkedHashMap<>();

    /** The newest listed job of each key. */
    private final Map<JobKey, Job> keys = new HashMap<>();

    /** The finished jobs that are listed, in the order in which they ended. */
    private final Queue<JobId> finished = new ArrayDeque<>();

    private JobId nextId = JobId.FIRST;

    /** Also if the program is exiting. */
    private boolean closed;

    JobTable(Runner runner, Timers timers, EngineSettings settings, Listeners listeners) {
        this.runner = runner;
        this.timers = timers;
        this.settings = settings;
        this.usualLane = new Lane(settings.maxRunning());
        this.cardLane = settings.maxOnGraphicsCard().isPresent()
                ? new Lane(settings.maxOnGraphicsCard().getAsInt()) : usualLane;
        this.listeners = listeners;
    }

    Job submit(JobRequest request) {
        return locked(() -> {
            requireOpen();
            request.key().ifPresent(this::requireFree);
            requireOwn(request.dependencies());
            Job added = new Job(this, JobSnapshot.queued(nextId, request), request);
            nextId = nextId.next();
            jobs.put(added.id(), added);
            request.key().ifPresent(key -> keys.put(key, added));
            listeners.stateChanged(added.current());
            queueOrWait(added, request.dependencies());
            fillFreeTurns();
            return added;
        });
    }

    private void queueOrWait(Job added, List<Job> needed) {
        if (added.current().dependencies().stream().anyMatch(JobDependency::isBroken)) {
            finish(added, added.current().cancelled(StopReason.DEPENDENCY));
            return;
        }
        List<Job> unfinished = needed.stream().filter(job -> !job.current().state().isFinished()).toList();
        if (unfinished.isEmpty()) {
            queueUp(added);
        } else {
            dependencies.add(added, unfinished);
        }
    }

    private void queueUp(Job job) {
        laneOf(job).queue().add(job);
    }

    private Lane laneOf(Job job) {
        return job.request().usesGraphicsCard() ? cardLane : usualLane;
    }

    private void requireOwn(List<Job> needed) {
        needed.stream().filter(job -> !job.isIn(this)).findFirst().ifPresent(job -> {
            throw new IllegalArgumentException("Job " + job.id() + " belongs to another engine. A job can only depend"
                    + " on jobs of its own engine.");
        });
    }

    /** In here because of the lock: no listener can be added once the engine is closed. */
    void addListener(JobListener listener) {
        locked(() -> {
            requireOpen();
            listeners.add(listener);
            return null;
        });
    }

    boolean isClosed() {
        return locked(() -> closed || runner.isExiting());
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("The engine is closed, or the program is exiting. If you closed it, create"
                    + " a new one to run more jobs.");
        }
    }

    /** A stopped job keeps its key while its source works: what that saves must not meet a second job. */
    private void requireFree(JobKey key) {
        boolean isUsed = Stream.concat(Stream.ofNullable(keys.get(key)), preparing.keySet().stream())
                .filter(job -> job.request().key().equals(Optional.of(key)))
                .anyMatch(job -> preparing.containsKey(job) || !job.current().state().isFinished());
        if (isUsed) {
            throw new IllegalArgumentException("The key " + key + " is in use: its job hasn't ended, or was stopped but"
                    + " its source still works. Try again later, or choose another key.");
        }
    }

    /** @throws IllegalStateException if the source of the job is calling this */
    void requireOtherThanSourceOf(Job job) {
        locked(() -> {
            requireOtherThan(Stream.ofNullable(preparing.get(job)));
            return null;
        });
    }

    private static void requireOtherThan(Stream<Preparation> sources) {
        if (sources.anyMatch(Preparation::isCurrentThread)) {
            throw new IllegalStateException("The source of a task can't wait for its own job or close its engine: that"
                    + " would wait for the source itself.");
        }
    }

    List<JobSnapshot> snapshots() {
        return locked(() -> jobs.values().stream().map(Job::current).toList());
    }

    Optional<Job> find(JobId id) {
        return locked(() -> Optional.ofNullable(jobs.get(id)));
    }

    Optional<Job> find(JobKey key) {
        return locked(() -> Optional.ofNullable(keys.get(key)));
    }

    JobSnapshot snapshot(Job job) {
        return locked(job::current);
    }

    Optional<FFmpegProcess> process(Job job) {
        return locked(() -> Optional.ofNullable(running.get(job)).flatMap(current -> current.run().process()));
    }

    List<JobAttempt> attempts(Job job) {
        return locked(() -> {
            Running now = running.get(job);
            return job.attempts(Optional.ofNullable(now).map(current -> current.run().log()));
        });
    }

    void stop(Job job) {
        locked(() -> {
            switch (job.current().state()) {
                case QUEUED -> {
                    // Otherwise closing was first. The job then ends when its source or start has returned.
                    if (!closed) {
                        stopBeforeRun(job);
                    }
                }
                case RUNNING -> stopRun(job, StopReason.REQUESTED);
                case STOPPING, COMPLETED, STOPPED, ABORTED, CANCELLED, FAILED -> {}
            }
            return null;
        });
    }

    private void stopBeforeRun(Job job) {
        Starting start = starting.get(job);
        if (start == null) {
            cancel(job, StopReason.REQUESTED);
        } else {
            start.stop(StopReason.REQUESTED);
        }
    }

    void stopAll() {
        locked(() -> {
            if (!closed) {
                cancelWaiting(StopReason.REQUESTED);
                preparing.keySet().stream()
                        .filter(job -> !job.current().state().isFinished())
                        .toList()
                        .forEach(job -> cancel(job, StopReason.REQUESTED));
            }
            stopRuns(StopReason.REQUESTED);
            return null;
        });
    }

    /**
     * Ends all jobs and takes no more.
     *
     * @return waits for each job that is still ending, and for each source that still works
     */
    List<Uninterrupted.Wait> close() {
        return locked(() -> {
            requireOtherThan(preparing.values().stream());
            closed = true;
            cancelWaiting(StopReason.ENGINE_CLOSED);
            stopRuns(StopReason.ENGINE_CLOSED);
            preparing.values().forEach(Preparation::interrupt);
            return Stream.concat(
                            Stream.concat(running.keySet().stream(), starting.keySet().stream())
                                    .<Uninterrupted.Wait>map(job -> job::await),
                            preparing.values().stream().<Uninterrupted.Wait>map(source -> source::await))
                    .toList();
        });
    }

    /** Also those that are just being started. */
    private void stopRuns(StopReason reason) {
        starting.values().forEach(start -> start.stop(reason));
        running.keySet().stream()
                .filter(job -> job.current().state() == JobState.RUNNING)
                .toList()
                .forEach(job -> stopRun(job, reason));
    }

    /**
     * Cancels those that have no turn, the newest first. What depends on a job is always newer, so all get this reason
     * and none is cancelled because of another.
     */
    private void cancelWaiting(StopReason reason) {
        Stream.of(usualLane.queue(), cardLane.queue(), pausing.keySet(), dependencies.waiting())
                .flatMap(Collection::stream)
                // Both lanes can be the same.
                .distinct()
                .sorted(Comparator.comparing((Job job) -> job.id().value()).reversed())
                // One that has just ended can still be here, if its end showed that the program exits.
                .filter(job -> !job.current().state().isFinished())
                .toList()
                .forEach(job -> cancel(job, reason));
    }

    private void cancel(Job job, StopReason reason) {
        laneOf(job).queue().remove(job);
        Optional.ofNullable(pausing.remove(job)).ifPresent(Timers.Timer::cancel);
        finish(job, job.current().cancelled(reason));
    }

    private void stopRun(Job job, StopReason reason) {
        changeState(job, job.current().stopping(reason));
        running.get(job).run().stop();
    }

    private void fillFreeTurns() {
        fillFreeTurns(usualLane);
        if (cardLane != usualLane) {
            fillFreeTurns(cardLane);
        }
    }

    private void fillFreeTurns(Lane lane) {
        long free = lane.turns() - Stream.of(preparing.keySet(), starting.keySet(), running.keySet())
                .flatMap(Collection::stream).filter(job -> laneOf(job) == lane).count();
        for (; free > 0 && !lane.queue().isEmpty(); free--) {
            giveTurn(lane.queue().pollFirst());
        }
    }

    private void giveTurn(Job job) {
        switch (job.request().work()) {
            case JobRequest.Work.Ready(FFmpegTask task) -> start(job, task);
            case JobRequest.Work.Later(TaskSource source) -> {
                if (runner.isExiting()) {
                    // Otherwise the source could save that the job runs, although it only waited.
                    exit(job, StopReason.ENGINE_CLOSED);
                    return;
                }
                Preparation preparation = new Preparation(job.id(), source, outcome -> prepared(job, outcome));
                preparing.put(job, preparation);
                preparation.start();
            }
        }
    }

    /** Called on the thread of the source, once that has returned. */
    private void prepared(Job job, Preparation.Outcome outcome) {
        locked(() -> {
            preparing.remove(job);
            if (!job.current().state().isFinished()) {
                goOn(job, outcome);
            }
            fillFreeTurns();
            return null;
        });
    }

    private void goOn(Job job, Preparation.Outcome outcome) {
        if (closed || runner.isExiting()) {
            // Whatever the source did: core refuses to work then, so most sources fail.
            exit(job, StopReason.ENGINE_CLOSED);
            return;
        }
        switch (outcome) {
            case Preparation.Outcome.Ready(FFmpegTask task) -> start(job, task);
            case Preparation.Outcome.Withdrawn() -> cancel(job, StopReason.WITHDRAWN);
            case Preparation.Outcome.Failed(JobFailure failure, boolean isMistake) -> {
                job.addAttempt(Optional.empty(), Optional.of(failure));
                if (isMistake) {
                    finish(job, job.current().failed(failure, List.of()));
                } else {
                    attemptFailed(job, failure, List.of(), true);
                }
            }
        }
    }

    private void start(Job job, FFmpegTask task) {
        int attempts = job.current().failedAttempts();
        // The last attempt keeps what it has made, for people to look at.
        FFmpegTask attempt = hasAnotherAttempt(job) ? task.deleteOutputOnFailure() : task;
        starting.put(job, new Starting());
        JobWorker.start(
                job.id(), () -> runner.start(attempt, progress -> report(job, attempts, progress)),
                start -> started(job, start), end -> ended(job, end));
    }

    /** Called by the worker of the job, once the start has returned. */
    private void started(Job job, RunStart start) {
        locked(() -> {
            Starting meanwhile = starting.remove(job);
            switch (start) {
                case RunStart.Started(ActiveRun run) -> {
                    running.put(job, new Running(run, job.request().timeLimit()
                            .map(limit -> timers.after(limit, () -> stopAfterLimit(job, run)))));
                    changeState(job, job.current().running());
                    meanwhile.progress.ifPresent(progress -> changeProgress(job, progress));
                    meanwhile.stop.ifPresent(reason -> stopRun(job, reason));
                }
                case RunStart.NotStarted(JobFailure failure) -> {
                    job.addAttempt(Optional.empty(), Optional.of(failure));
                    finish(job, meanwhile.stop
                            .map(reason -> job.current().waitingForAnotherAttempt(failure).cancelled(reason))
                            .orElseGet(() -> job.current().failed(withEarlier(job, failure), List.of())));
                }
                case RunStart.Exiting() -> exit(job, meanwhile.stop.orElse(StopReason.ENGINE_CLOSED));
            }
            fillFreeTurns();
            return null;
        });
    }

    private static boolean hasAnotherAttempt(Job job) {
        return job.current().failedAttempts() < job.request().retries().count();
    }

    /** Otherwise "the file exists already" would hide why the first attempt failed. */
    private static JobFailure withEarlier(Job job, JobFailure failure) {
        return job.current().failure()
                .map(earlier -> new JobFailure(
                        failure.message() + "\nThe attempt before had failed: " + earlier.message(),
                        failure.exitCode()))
                .orElse(failure);
    }

    private void attemptFailed(Job job, JobFailure failure, List<String> errors, boolean canGoOn) {
        boolean isEnding = closed || runner.isExiting();
        if (!hasAnotherAttempt(job) || job.current().state() == JobState.STOPPING
                || !canGoOn && !isEnding) {
            finish(job, job.current().failed(failure, errors));
            return;
        }
        changeState(job, job.current().waitingForAnotherAttempt(failure));
        if (isEnding) {
            exit(job, StopReason.ENGINE_CLOSED);
            return;
        }
        int attempts = job.current().failedAttempts();
        Duration pause = job.request().retries().pause();
        pausing.put(job, timers.after(pause, () -> endPause(job, attempts)));
    }

    /** Can come late, so it looks whether the job is still in this pause. */
    private void endPause(Job job, int attempts) {
        locked(() -> {
            if (pausing.containsKey(job) && job.current().failedAttempts() == attempts) {
                pausing.remove(job);
                queueUp(job);
                fillFreeTurns();
            }
            return null;
        });
    }

    /** Can come late, so it looks whether this run is still the one of the job. */
    private void stopAfterLimit(Job job, ActiveRun run) {
        locked(() -> {
            Running current = running.get(job);
            if (current != null && current.run() == run && job.current().state() == JobState.RUNNING) {
                stopRun(job, StopReason.TIME_LIMIT);
            }
            return null;
        });
    }

    /** Takes no more jobs, and cancels those that wait. Core stops the ones that are running. */
    private void exit(Job job, StopReason reason) {
        closed = true;
        cancelWaiting(StopReason.ENGINE_CLOSED);
        cancel(job, reason);
    }

    /** Can come late, so it looks whether this attempt is still going on. */
    private void report(Job job, int attempts, Progress progress) {
        locked(() -> {
            if (!job.current().state().isFinished() && job.current().failedAttempts() == attempts) {
                Optional.ofNullable(starting.get(job)).ifPresentOrElse(
                        start -> start.progress = Optional.of(progress), () -> changeProgress(job, progress));
            }
            return null;
        });
    }

    private void changeProgress(Job job, Progress progress) {
        job.change(job.current().withProgress(progress));
        listeners.progressed(job.current());
    }

    /** Called by the worker of the job, once no process of it is left. */
    private void ended(Job job, RunEnd end) {
        locked(() -> {
            Running over = running.remove(job);
            over.limit().ifPresent(Timers.Timer::cancel);
            job.addAttempt(Optional.of(over.run().log()), end.reason());
            switch (end) {
                case RunEnd.Ended(var result) -> finish(job, job.current().ended(result));
                // After a signal, core keeps the files, so another attempt couldn't start.
                case RunEnd.Failed(var failure, var errors, boolean bySignal) ->
                        attemptFailed(job, failure, errors, !bySignal);
                case RunEnd.Lost(var failure) -> finish(job, job.current().failed(failure, List.of()));
            }
            if (!closed && runner.isExiting()) {
                // Nothing in a pause would notice.
                closed = true;
                cancelWaiting(StopReason.ENGINE_CLOSED);
            }
            fillFreeTurns();
            return null;
        });
    }

    /** Sets the end of a job, and lets go on or cancels what depends on it. No recursion: a chain can be long. */
    private void finish(Job job, JobSnapshot last) {
        end(job, last);
        if (!closed && isBecauseOfExit(job)) {
            // These jobs are still wanted after the next start of the program, so they need the right reason.
            closed = true;
            cancelWaiting(StopReason.ENGINE_CLOSED);
        }
        Queue<Job> ended = new ArrayDeque<>(List.of(job));
        while (!ended.isEmpty()) {
            JobSnapshot needed = ended.element().current();
            for (Job waiting : dependencies.remove(ended.remove())) {
                JobSnapshot next = waiting.current().withEnded(needed);
                if (needed.state() != JobState.COMPLETED) {
                    end(waiting, next.cancelled(StopReason.DEPENDENCY));
                    ended.add(waiting);
                    continue;
                }
                waiting.change(next);
                listeners.progressed(next);
                if (!dependencies.isWaiting(waiting)) {
                    queueUp(waiting);
                }
            }
        }
    }

    /** Core stops FFmpeg when the program exits, and FFmpeg can also be told by the system and fail. */
    private boolean isBecauseOfExit(Job job) {
        JobSnapshot last = job.current();
        return last.stopReason().equals(Optional.of(StopReason.ENGINE_CLOSED))
                || last.state() != JobState.COMPLETED && dependencies.isNeeded(job) && runner.isExiting();
    }

    private void end(Job job, JobSnapshot last) {
        changeState(job, last);
        finished.add(job.id());
        if (finished.size() > settings.keptFinished()) {
            Job dropped = jobs.remove(finished.remove());
            dropped.request().key().ifPresent(key -> keys.remove(key, dropped));
        }
    }

    /** Listeners get the changes in the order in which they happen, because this is only called under the lock. */
    private void changeState(Job job, JobSnapshot next) {
        job.change(next);
        listeners.stateChanged(next);
    }

    private <T> T locked(Supplier<T> action) {
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }
}
