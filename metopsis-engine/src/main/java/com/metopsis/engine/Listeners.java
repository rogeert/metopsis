package com.metopsis.engine;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/** All listeners of an engine. */
final class Listeners {

    private final ListenerLimits limits;
    private final List<ListenerQueue> queues = new CopyOnWriteArrayList<>();

    Listeners(ListenerLimits limits) {
        this.limits = limits;
    }

    synchronized void add(JobListener listener) {
        Optional<ListenerQueue> existing = find(listener);
        if (existing.filter(queue -> !queue.isDone()).isPresent()) {
            throw new IllegalArgumentException("This listener was already added. Add each one only once.");
        }
        existing.ifPresent(queues::remove);
        ListenerQueue queue = new ListenerQueue(listener, limits);
        queues.add(queue);
        queue.start();
    }

    /** A listener that was removed because it was stuck is still known here, so removing it is no error. */
    synchronized void remove(JobListener listener) {
        ListenerQueue queue = find(listener)
                .orElseThrow(() -> new IllegalArgumentException("This listener was not added. Keep the object that you"
                        + " add, and remove that one: a lambda that is written twice makes two different listeners."));
        queues.remove(queue);
        queue.drop();
    }

    void stateChanged(JobSnapshot job) {
        queues.forEach(queue -> queue.addState(job));
    }

    void progressed(JobSnapshot job) {
        queues.forEach(queue -> queue.addProgress(job));
    }

    /** Runs what closes the engine. If a listener does that, others that close the engine don't wait for it. */
    void whileClosing(Runnable closing) {
        Optional<ListenerQueue> caller =
                queues.stream().filter(ListenerQueue::isCurrentThread).findFirst();
        caller.ifPresent(queue -> queue.setInsideClose(true));
        try {
            closing.run();
        } finally {
            caller.ifPresent(queue -> queue.setInsideClose(false));
        }
    }

    /** Waits a limited time until every listener has received the last changes. */
    void finish() {
        long deadline = System.nanoTime() + limits.closing().toNanos();
        queues.forEach(ListenerQueue::finish);
        queues.forEach(queue -> Uninterrupted.run(() -> queue.awaitDone(deadline)));
    }

    private Optional<ListenerQueue> find(JobListener listener) {
        return queues.stream().filter(queue -> queue.isFor(listener)).findFirst();
    }
}
