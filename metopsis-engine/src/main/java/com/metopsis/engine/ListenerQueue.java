package com.metopsis.engine;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The changes that wait for one listener, and the thread that delivers them. */
final class ListenerQueue {

    private static final Logger LOG = LoggerFactory.getLogger(ListenerQueue.class);
    private static final String THREAD_NAME = "metopsis-listener";

    /** Something to deliver. Progress can be replaced while it waits. */
    private static final class Change {
        private JobSnapshot job;

        private Change(JobSnapshot job) {
            this.job = job;
        }
    }

    private enum Phase {
        /** Takes changes and delivers them. */
        OPEN,
        /** No more changes come; those that wait are still delivered. */
        FINISHING,
        /** Nothing is delivered any more. */
        DONE
    }

    private final JobListener listener;

    /** For the log. Not its toString, which could wait for a lock that the listener holds, and so block the engine. */
    private final String name;

    /** The log itself is stuck then, so telling that there would hold up the engine too. */
    private final boolean isLog;

    private final ListenerLimits limits;
    private final Thread thread;

    /** Never held during a call of the listener. */
    private final Lock lock = new ReentrantLock();

    private final Condition changed = lock.newCondition();

    // Everything below is guarded by the lock.

    private final Queue<Change> waiting = new ArrayDeque<>();

    /** The progress that waits and can still be replaced, because nothing else happened to its job since. */
    private final Map<JobId, Change> replaceable = new HashMap<>();

    private Phase phase = Phase.OPEN;
    private boolean calling;
    private long callStarted;
    private boolean insideClose;

    ListenerQueue(JobListener listener, ListenerLimits limits) {
        this.listener = listener;
        this.name = listener.getClass().getName();
        this.isLog = listener instanceof JobLog;
        this.limits = limits;
        this.thread = Thread.ofVirtual().name(THREAD_NAME).unstarted(this::deliver);
    }

    void start() {
        thread.start();
    }

    boolean isFor(JobListener other) {
        return listener == other;
    }

    boolean isCurrentThread() {
        return thread == Thread.currentThread();
    }

    boolean isDone() {
        lock.lock();
        try {
            return phase == Phase.DONE;
        } finally {
            lock.unlock();
        }
    }

    void addState(JobSnapshot job) {
        lock.lock();
        try {
            replaceable.remove(job.id());
            add(new Change(job));
        } finally {
            lock.unlock();
        }
    }

    void addProgress(JobSnapshot job) {
        lock.lock();
        try {
            Change older = replaceable.get(job.id());
            if (older != null) {
                older.job = job;
                return;
            }
            Change change = new Change(job);
            replaceable.put(job.id(), change);
            add(change);
        } finally {
            lock.unlock();
        }
    }

    private void add(Change change) {
        if (phase != Phase.OPEN) {
            return;
        }
        waiting.add(change);
        if (waiting.size() > limits.waiting() && isStuck()) {
            if (!isLog) {
                LOG.warn("The job listener {} was removed: {} changes wait for it, and it has not returned for {}"
                        + " seconds. Move slow work out of the listener.",
                        name, waiting.size(), limits.call().toSeconds());
            }
            end();
        }
        changed.signalAll();
    }

    /** A listener that closes the engine waits for its jobs, which can take long, but isn't stuck. */
    private boolean isStuck() {
        return calling && !insideClose && System.nanoTime() - callStarted > limits.call().toNanos();
    }

    /** Delivers what waits, and nothing after that. */
    void finish() {
        lock.lock();
        try {
            if (phase == Phase.OPEN) {
                phase = Phase.FINISHING;
                changed.signalAll();
            }
        } finally {
            lock.unlock();
        }
    }

    /** Delivers nothing more. A call that has begun goes on. */
    void drop() {
        lock.lock();
        try {
            end();
        } finally {
            lock.unlock();
        }
    }

    /** While a listener closes the engine itself, nobody waits for it. */
    void setInsideClose(boolean inside) {
        lock.lock();
        try {
            insideClose = inside;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Waits until everything is delivered, or drops the rest at the deadline.
     *
     * @param deadline in the time of {@link System#nanoTime()}
     */
    void awaitDone(long deadline) throws InterruptedException {
        lock.lockInterruptibly();
        try {
            while (phase != Phase.DONE && !insideClose) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    if (!isLog) {
                        LOG.warn("The engine was closed before the job listener {} had received all changes. "
                                + "Move slow work out of the listener.", name);
                    }
                    end();
                } else {
                    changed.awaitNanos(left);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    private void end() {
        phase = Phase.DONE;
        waiting.clear();
        replaceable.clear();
        changed.signalAll();
    }

    private void deliver() {
        boolean failedBefore = false;
        for (Optional<JobSnapshot> next = next(); next.isPresent(); next = next()) {
            try {
                JobSnapshot job = next.get();
                JobLogContext.run(job.id(), () -> listener.changed(job));
            } catch (Throwable e) {
                // Also for an Error: the other changes must still be delivered.
                if (!failedBefore) {
                    LOG.warn("The job listener {} failed. It still gets the next changes, and further failures are not "
                            + "logged.", name, e);
                    failedBefore = true;
                }
            }
        }
    }

    /** Waits for the next change; empty when there will be none. */
    private Optional<JobSnapshot> next() {
        lock.lock();
        try {
            calling = false;
            while (phase == Phase.OPEN && waiting.isEmpty()) {
                changed.awaitUninterruptibly();
            }
            Change next = waiting.poll();
            if (next == null) {
                end();
                return Optional.empty();
            }
            replaceable.remove(next.job.id(), next);
            calling = true;
            callStarted = System.nanoTime();
            return Optional.of(next.job);
        } finally {
            lock.unlock();
        }
    }
}
