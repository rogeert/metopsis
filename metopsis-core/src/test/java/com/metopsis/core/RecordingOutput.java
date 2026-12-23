package com.metopsis.core;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Keeps the lines of a {@link FakeTool} and tells when it is ready. Test programs outside the test JVM use it too, so
 * it must not need AssertJ.
 */
final class RecordingOutput implements OutputReader {

    private final List<String> lines = new CopyOnWriteArrayList<>();
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile boolean finished;

    @Override
    public void line(String line) {
        lines.add(line);
        if (line.equals(FakeTool.READY)) {
            ready.countDown();
        }
    }

    @Override
    public void finish() {
        finished = true;
    }

    void awaitReady() throws InterruptedException {
        if (!ready.await(20, TimeUnit.SECONDS)) {
            throw new IllegalStateException("The fake tool didn't get ready; it wrote " + lines);
        }
    }

    List<String> lines() {
        return lines;
    }

    boolean isFinished() {
        return finished;
    }
}
