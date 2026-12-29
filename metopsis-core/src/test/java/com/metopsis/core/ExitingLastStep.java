package com.metopsis.core;

import com.metopsis.core.FakeTool.Behaviour;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.LockSupport;

/** A host application that exits while the last step of a run is going on. */
final class ExitingLastStep {

    static final String FINISHED = "finished";
    static final String CLEANED_UP = "cleaned up";

    private ExitingLastStep() {}

    /** @param args whether the last step goes on until it is told to give up */
    public static void main(String[] args) {
        boolean isEndless = Boolean.parseBoolean(args[0]);
        CompletableFuture<Void> begun = new CompletableFuture<>();
        FFmpegRun.start(FakeTool.command(Behaviour.PROGRESS), progress -> {}, (ending, isAbandoned) -> {
            begun.complete(null);
            LockSupport.parkNanos(Duration.ofMillis(500).toNanos());
            if (!isEndless) {
                System.out.println(FINISHED);
                return;
            }
            while (!isAbandoned.getAsBoolean()) {
                Thread.onSpinWait();
            }
            LockSupport.parkNanos(Duration.ofMillis(500).toNanos());
            System.out.println(CLEANED_UP);
            throw new FFmpegRun.AbandonedException();
        });
        begun.join();
        System.exit(0);
    }
}
