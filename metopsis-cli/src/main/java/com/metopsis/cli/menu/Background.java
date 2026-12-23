package com.metopsis.cli.menu;

import com.metopsis.cli.client.ServiceException;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** Does slow things beside the menu, so that it never stands still. Results come back on the thread of the menu. */
final class Background {

    /** Something that asks the service or reads files. */
    interface Task<T> {
        T run() throws ServiceException;
    }

    private final Executor executor;
    private final Queue<Runnable> results = new ConcurrentLinkedQueue<>();
    private final AtomicInteger open = new AtomicInteger();

    Background(Executor executor) {
        this.executor = executor;
    }

    <T> void run(Task<T> task, Consumer<T> done, Consumer<ServiceException> failed) {
        open.incrementAndGet();
        executor.execute(() -> {
            Runnable result;
            try {
                T value = task.run();
                result = () -> done.accept(value);
            } catch (ServiceException e) {
                result = () -> failed.accept(e);
            } catch (RuntimeException e) {
                // A mistake in the program. The thread of the menu must see it.
                result = () -> {
                    throw e;
                };
            }
            results.add(result);
        });
    }

    boolean isBusy() {
        return open.get() > 0;
    }

    void deliver() {
        Runnable result = results.poll();
        while (result != null) {
            open.decrementAndGet();
            result.run();
            result = results.poll();
        }
    }
}
