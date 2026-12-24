package com.metopsis.engine;

import com.metopsis.core.FFmpegTask;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/** A source that works until a test lets it return. */
final class HeldSource implements TaskSource {

    private final CountDownLatch called = new CountDownLatch(1);
    private final CompletableFuture<FFmpegTask> answer = new CompletableFuture<>();
    private final AtomicInteger interrupts = new AtomicInteger();

    @Override
    public FFmpegTask prepare() throws Exception {
        called.countDown();
        while (true) {
            try {
                return answer.get(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                // Goes on, like a driver that ignores interrupts, so that a test can see who waits.
                interrupts.incrementAndGet();
            } catch (ExecutionException e) {
                throw e.getCause() instanceof Exception problem ? problem : e;
            } catch (TimeoutException e) {
                throw new IllegalStateException("No test let this source return.", e);
            }
        }
    }

    void awaitCall() throws InterruptedException {
        if (!called.await(20, TimeUnit.SECONDS)) {
            throw new IllegalStateException("The source was not called.");
        }
    }

    boolean wasCalled() {
        return called.getCount() == 0;
    }

    void giveTask(FFmpegTask task) {
        answer.complete(task);
    }

    void fail(Exception problem) {
        answer.completeExceptionally(problem);
    }

    int interrupts() {
        return interrupts.get();
    }
}
