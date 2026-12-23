package com.metopsis.core;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Decides which processes belong to a run, and which of them may be ended. Works on plain data only, so that every case
 * can be tested without a process.
 *
 * <p>A process ID alone proves nothing: systems use IDs again. Once a parent has ended, its ID can even appear as the
 * parent of older programs, whose own parent once had the same ID. So a process is only ours if all of this holds:
 *
 * <ul>
 *   <li>It was found while the process that Metopsis started was still running.
 *   <li>Its parent is that process, or another one that is proven ours, and it isn't older than its parent.
 *   <li>It runs the same program, such as the FFmpeg behind a launcher. This doesn't depend on the clock.
 *   <li>It didn't start in the future, which would mean that the clock was set back.
 * </ul>
 *
 * <p>In doubt it is left alone, even if an FFmpeg then stays behind: ending someone else's program is worse.
 */
final class OwnProcesses {

    private static final String WINDOWS_EXTENSION = ".exe";

    private OwnProcesses() {}

    /**
     * What was seen of a process at one moment. Whatever the system didn't tell is empty.
     *
     * @param start when it started
     * @param parentPid the ID of its parent
     * @param program the name of the program it runs, from {@link #programName}
     */
    record Seen(long pid, Optional<Instant> start, Optional<Long> parentPid, Optional<String> program, boolean alive) {

        private boolean isSameAs(Seen other) {
            return pid == other.pid && start.isPresent() && start.equals(other.start) && runsSameProgramAs(other);
        }

        private boolean runsSameProgramAs(Seen other) {
            return program.isPresent() && program.equals(other.program);
        }

        private boolean isAtLeastAsYoungAs(Seen other) {
            return start.isPresent() && other.start.isPresent() && !start.get().isBefore(other.start.get());
        }

        private boolean startedAfter(Instant moment) {
            return start.isEmpty() || start.get().isAfter(moment);
        }
    }

    /**
     * The file name of an executable, in the form that makes different spellings of the same program equal. Empty if
     * there is none. Never throws, because stopping a process must not fail over a strange name.
     */
    static Optional<String> programName(String executable) {
        try {
            return Optional.ofNullable(Path.of(executable).getFileName())
                    .map(file -> file.toString().toLowerCase(Locale.ROOT))
                    .map(OwnProcesses::withoutExtension)
                    .filter(name -> !name.isEmpty());
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
    }

    private static String withoutExtension(String name) {
        return name.endsWith(WINDOWS_EXTENSION) ? name.substring(0, name.length() - WINDOWS_EXTENSION.length()) : name;
    }

    /**
     * The processes that certainly belong to a run.
     *
     * @param rootAtStart the process of the run, as seen when it was started
     * @param rootAfterLookup the same process, as seen after the others were looked up
     * @param found what the system listed below it
     * @param lookupTime when that was
     */
    static List<Seen> proven(Seen rootAtStart, Seen rootAfterLookup, List<Seen> found, Instant lookupTime) {
        if (!rootAfterLookup.alive() || !rootAfterLookup.isSameAs(rootAtStart)) {
            return List.of();
        }
        Map<Long, Seen> proven = new HashMap<>(Map.of(rootAtStart.pid(), rootAtStart));
        boolean foundMore = true;
        while (foundMore) {
            foundMore = false;
            for (Seen process : found) {
                if (!proven.containsKey(process.pid()) && isChildOfOne(proven, process, lookupTime)) {
                    proven.put(process.pid(), process);
                    foundMore = true;
                }
            }
        }
        return found.stream()
                .filter(process -> process.pid() != rootAtStart.pid() && process.equals(proven.get(process.pid())))
                .toList();
    }

    private static boolean isChildOfOne(Map<Long, Seen> proven, Seen process, Instant lookupTime) {
        Optional<Seen> parent = process.parentPid().map(proven::get);
        return parent.isPresent()
                && process.isAtLeastAsYoungAs(parent.get())
                && process.runsSameProgramAs(parent.get())
                && !process.startedAfter(lookupTime);
    }

    /**
     * Whether a process may be ended now.
     *
     * @param rootAtStart the process of the run, as seen when it was started
     * @param whenProven the process as it was when {@link #proven} returned it
     * @param now the same process ID at this moment
     */
    static boolean mayEnd(Seen rootAtStart, Seen whenProven, Seen now) {
        return now.alive()
                && now.isSameAs(whenProven)
                && now.runsSameProgramAs(rootAtStart)
                && now.isAtLeastAsYoungAs(rootAtStart);
    }
}
