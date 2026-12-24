package com.metopsis.engine;

import com.metopsis.core.FFmpegProcess;
import com.metopsis.core.FFmpegTask;
import com.metopsis.core.Progress;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.SequencedSet;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * All jobs of an engine and the queue. Decides what runs next.
 *
 * <p>One lock guards everything, including the start of FFmpeg. So a stop comes either before the start, and the job is
 * cancelled, or after it, and reaches the run. The lock is never held while waiting for a run to end.
 */
final class JobTable {

    private final Runner runner;
    private final EngineSettings settings;
    private final Listeners listeners;

    /** Fair, so that a row of failing starts can't keep the others waiting. */
    private final Lock lock = new ReentrantLock(true);

    // Everything below is guarded by the lock, and so is what a job holds.

    /** The jobs that are listed, in the order of submission. */
    private final Map<JobId, Job> jobs = new LinkedHashMap<>();

    private final SequencedSet<Job> queue = new LinkedHashSet<>();
    private final Map<Job, ActiveRun> running = new LinkedHashMap<>();

    /** The finished jobs that are listed, in the order in which they ended. */
    private final Queue<JobId> finished = new ArrayDeque<>();

    private JobId nextId = JobId.FIRST;
    private boolean closed;

    JobTable(Runner runner, EngineSettings settings, Listeners listeners) {
        this.runner = runner;
        this.settings = settings;
        this.listeners = listeners;
    }

    Job submit(String name, FFmpegTask task) {
        return locked(() -> {
            requireOpen();
            Job added = new Job(this, JobSnapshot.queued(nextId, name), task);
            nextId = nextId.next();
            jobs.put(added.id(), added);
            queue.addLast(added);
            listeners.stateChanged(added.current());
            // One attempt is enough: if older jobs wait although a turn is free, a worker is already starting them.
            startNext();
            return added;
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

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("The engine is closed, or the program is exiting. If you closed it, create"
                    + " a new one to run more jobs.");
        }
    }

    List<JobSnapshot> snapshots() {
        return locked(() -> jobs.values().stream().map(Job::current).toList());
    }

    Optional<Job> find(JobId id) {
        return locked(() -> Optional.ofNullable(jobs.get(id)));
    }

    JobSnapshot snapshot(Job job) {
        return locked(job::current);
    }

    Optional<FFmpegProcess> process(Job job) {
        return locked(() -> Optional.ofNullable(running.get(job)).flatMap(ActiveRun::process));
    }

    void stop(Job job) {
        locked(() -> {
            switch (job.current().state()) {
                case QUEUED -> cancel(job, StopReason.REQUESTED);
                case RUNNING -> stopRun(job, StopReason.REQUESTED);
                case STOPPING, COMPLETED, STOPPED, ABORTED, CANCELLED, FAILED -> {}
            }
            return null;
        });
    }

    void stopAll() {
        locked(() -> stopEverything(StopReason.REQUESTED));
    }

    /**
     * Ends all jobs and takes no more.
     *
     * @return the jobs that are still ending
     */
    List<Job> close() {
        return locked(() -> {
            closed = true;
            return stopEverything(StopReason.ENGINE_CLOSED);
        });
    }

    private List<Job> stopEverything(StopReason reason) {
        cancelQueue(reason);
        running.keySet().stream()
                .filter(job -> job.current().state() == JobState.RUNNING)
                .toList()
                .forEach(job -> stopRun(job, reason));
        return List.copyOf(running.keySet());
    }

    private void cancelQueue(StopReason reason) {
        List.copyOf(queue).forEach(job -> cancel(job, reason));
    }

    private void cancel(Job job, StopReason reason) {
        queue.remove(job);
        finish(job, job.current().cancelled(reason));
    }

    private void stopRun(Job job, StopReason reason) {
        changeState(job, job.current().stopping(reason));
        running.get(job).stop();
    }

    /** Lets go of the lock between two starts, because each can take a moment. */
    private void fillFreeTurns() {
        while (locked(this::startNext)) {}
    }

    /**
     * Starts the job that waits longest, if one may start.
     *
     * @return whether there was one, also if its start failed; then the next can be tried
     */
    private boolean startNext() {
        if (queue.isEmpty() || running.size() >= settings.maxRunning()) {
            return false;
        }
        Job job = queue.removeFirst();
        switch (start(job)) {
            case RunStart.Started(ActiveRun run) -> {
                running.put(job, run);
                changeState(job, job.current().running());
                JobWorker.start(job.id(), run, end -> ended(job, end));
            }
            case RunStart.NotStarted(JobFailure failure) -> finish(job, job.current().failed(failure, List.of()));
            case RunStart.Exiting() -> {
                // Core stops the jobs that are running.
                closed = true;
                cancel(job, StopReason.ENGINE_CLOSED);
                cancelQueue(StopReason.ENGINE_CLOSED);
            }
        }
        return true;
    }

    private RunStart start(Job job) {
        try {
            return runner.start(job.task(), progress -> report(job, progress));
        } catch (Throwable e) {
            // Also for an Error: the job has left the queue, so it would never end.
            return new RunStart.NotStarted(JobWorker.unexpected(job.id(), e));
        }
    }

    private void report(Job job, Progress progress) {
        locked(() -> {
            if (!job.current().state().isFinished()) {
                job.change(job.current().withProgress(progress));
                listeners.progressed(job.current());
            }
            return null;
        });
    }

    /** Called by the worker of the job, once no process of it is left. */
    private void ended(Job job, RunEnd end) {
        locked(() -> {
            running.remove(job);
            finish(job, switch (end) {
                case RunEnd.Ended(var result) -> job.current().ended(result);
                case RunEnd.Failed(var failure, var errors) -> job.current().failed(failure, errors);
            });
            return startNext();
        });
        fillFreeTurns();
    }

    private void finish(Job job, JobSnapshot last) {
        changeState(job, last);
        finished.add(job.id());
        if (finished.size() > settings.keptFinished()) {
            jobs.remove(finished.remove());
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
