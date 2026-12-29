package com.metopsis.core;

import com.metopsis.core.OwnProcesses.Seen;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;

/**
 * Stops a process and everything it started: first by asking FFmpeg to finish its files, then by terminating it, then
 * by force. {@code ffmpeg} can be a launcher with the real FFmpeg as its child, so the whole tree has to go.
 */
final class StopSequence {

    private static final Logger LOG = LoggerFactory.getLogger(StopSequence.class);

    /** What a user presses to make FFmpeg finish early. */
    private static final char QUIT = 'q';
    private static final String UNKNOWN_PROGRAM = "A program";

    private static final Duration POLL_INTERVAL = Duration.ofMillis(20);

    private final Process process;

    private final Optional<String> program;
    private final Seen processAtStart;

    /** Only processes that {@link OwnProcesses} has proven to be ours, as they were seen then. */
    private final Map<ProcessHandle, Seen> descendants = new ConcurrentHashMap<>();

    private volatile boolean requested;
    private volatile boolean forced;

    /**
     * Prepares to stop a process that has just been started.
     *
     * @param executable what was started. It can be a script, which the system reports under another name
     */
    StopSequence(Process process, String executable) {
        this.process = process;
        this.program = OwnProcesses.programName(executable);
        this.processAtStart = lookAtProcess();
    }

    /** Whether a stop came before the process ended by itself. */
    boolean wasRequested() {
        return requested;
    }

    /** Whether the process had to be killed. */
    boolean wasForced() {
        return forced;
    }

    /**
     * Runs the sequence and returns when the processes are gone or killed. May run more than once at the same time; the
     * one with the shortest grace period then decides.
     *
     * @param grace how long to wait after each step
     */
    void run(Duration grace) {
        findDescendants();
        if (process.isAlive()) {
            requested = true;
        } else if (!isAnythingAlive()) {
            return;
        }
        askToQuit();
        if (endsWithin(grace)) {
            return;
        }
        String name = program.orElse(UNKNOWN_PROGRAM);
        // Without a grace period, it is no surprise that the process is still there.
        LoggingEventBuilder log = LOG.atLevel(grace.isZero() ? Level.DEBUG : Level.WARN);
        if (process.supportsNormalTermination()) {
            log.log("{} (process {}) didn't stop within {}; terminating it.", name, process.pid(), grace);
            process.destroy();
            if (endsWithin(grace)) {
                return;
            }
        }
        log.log("{} (process {}) didn't stop within {}; killing it. A file it was writing may be unusable.", name,
                process.pid(), grace);
        kill();
    }

    /** Waits until everything that was found is gone. */
    void awaitDescendants() throws InterruptedException {
        while (isAnyDescendantAlive()) {
            Thread.sleep(POLL_INTERVAL);
        }
    }

    /**
     * Remembers what the process has started so far, so that it can be stopped and waited for. To be called while the
     * process runs: afterwards nothing can be proven any more, and nothing is added.
     */
    void findDescendants() {
        if (!process.isAlive()) {
            return;
        }
        Map<Seen, ProcessHandle> found = new HashMap<>();
        process.descendants().forEach(handle -> found.put(look(handle), handle));
        List<Seen> proven =
                OwnProcesses.proven(processAtStart, lookAtProcess(), List.copyOf(found.keySet()), Instant.now());
        found.forEach((seen, handle) -> {
            if (proven.contains(seen)) {
                descendants.putIfAbsent(handle, seen);
            } else {
                LOG.debug("Not taking {} for a child of process {}.", seen, process.pid());
            }
        });
    }

    private Seen lookAtProcess() {
        return new Seen(
                process.pid(),
                process.info().startInstant(),
                Optional.empty(),
                program,
                process.isAlive());
    }

    /** Start time and program are empty if the ID belongs to another process by now. */
    private static Seen look(ProcessHandle handle) {
        return new Seen(
                handle.pid(),
                handle.info().startInstant(),
                handle.parent().map(ProcessHandle::pid),
                handle.info().command().flatMap(OwnProcesses::programName),
                handle.isAlive());
    }

    private void askToQuit() {
        try {
            OutputStream input = process.getOutputStream();
            input.write(QUIT);
            input.flush();
        } catch (IOException e) {
            LOG.debug("Process {} no longer reads its input.", process.pid());
        }
    }

    private void kill() {
        // Something may have been started since the last look.
        findDescendants();
        requested = true;
        forced = true;
        descendants.forEach(this::endIfOurs);
        // Safe without a check: Java ends exactly the process that it started, or nothing if that has ended.
        process.destroyForcibly();
    }

    private void endIfOurs(ProcessHandle handle, Seen whenProven) {
        Seen now = look(handle);
        if (OwnProcesses.mayEnd(processAtStart, whenProven, now)) {
            LOG.info("Ending {}, a child of process {}.", now, process.pid());
            // Java compares the start time once more.
            if (handle.destroyForcibly() || !handle.isAlive()) {
                return;
            }
            LOG.warn("The system refused to end process {}, a child of process {}.", now.pid(), process.pid());
        } else if (now.alive()) {
            LOG.warn("Leaving {} alone: it can't be proven that process {} started it.", now, process.pid());
        }
        // Don't wait for it either: it may never end.
        descendants.remove(handle);
    }

    /** Waits until the process and everything that was found is gone, or the time is up. */
    boolean endsWithin(Duration limit) {
        long start = System.nanoTime();
        // Not Duration.toNanos, which fails for very long ones.
        long nanos = TimeUnit.NANOSECONDS.convert(limit);
        try {
            while (isAnythingAlive()) {
                if (System.nanoTime() - start >= nanos) {
                    return false;
                }
                Thread.sleep(POLL_INTERVAL);
            }
            return true;
        } catch (InterruptedException e) {
            // Nobody waits patiently any more, so go on with the next step.
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** A launcher can end before the FFmpeg that it started. */
    private boolean isAnythingAlive() {
        return process.isAlive() || isAnyDescendantAlive();
    }

    /**
     * Asks each handle again and again, because {@link ProcessHandle#onExit()} only knows the ID: it could wait for a
     * stranger that got the ID later. {@link ProcessHandle#isAlive()} also compares the start time.
     */
    private boolean isAnyDescendantAlive() {
        return descendants.keySet().stream().anyMatch(ProcessHandle::isAlive);
    }
}
