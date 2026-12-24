package com.metopsis.core;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeoutException;

/**
 * A short run of a tool that answers on stdout, such as ffprobe.
 *
 * @param output everything it wrote to stdout
 * @param log what it wrote to stderr; the oldest lines are missing if it was much
 */
record CapturedProcess(ProcessExit exit, String output, List<LogLine> log) {

    private static final String LINE_BREAK = "\n";

    /** Enough for a slow disk, a slow server or a virus scanner. */
    static final Duration LIMIT = Duration.ofSeconds(30);

    /** Such a tool doesn't listen to a polite request, and has no file to finish. */
    private static final Duration GRACE = Duration.ZERO;

    /**
     * Runs a tool to its end. When this throws, no process is left.
     *
     * @throws TimeoutException if it took longer than {@code limit}
     */
    static CapturedProcess run(List<String> commandLine, Duration limit) throws InterruptedException, TimeoutException {
        List<String> lines = Collections.synchronizedList(new ArrayList<>());
        SupervisedProcess process = SupervisedProcess.start(commandLine, lines::add);
        ProcessExit exit = process.awaitOrStop(limit, GRACE);
        return new CapturedProcess(exit, String.join(LINE_BREAK, lines.toArray(String[]::new)), process.log());
    }
}
