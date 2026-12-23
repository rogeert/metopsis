package com.metopsis.engine;

/** Waits to the end even if the thread is interrupted, and keeps the interrupt for later. */
final class Uninterrupted {

    /** Something to wait for. It is started again after an interrupt. */
    @FunctionalInterface
    interface Wait {
        void run() throws InterruptedException;
    }

    private Uninterrupted() {}

    static void run(Wait wait) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    wait.run();
                    return;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
