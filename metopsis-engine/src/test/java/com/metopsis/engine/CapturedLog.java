package com.metopsis.engine;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/** What is logged by all threads while an action runs. The tests log to the error stream. */
final class CapturedLog {

    private CapturedLog() {}

    /** An action of a test that waits for something. */
    interface Action {
        void run() throws InterruptedException;
    }

    static String of(Action action) throws InterruptedException {
        PrintStream original = System.err;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
        try {
            action.run();
        } finally {
            System.setErr(original);
        }
        return log.toString(StandardCharsets.UTF_8);
    }
}
