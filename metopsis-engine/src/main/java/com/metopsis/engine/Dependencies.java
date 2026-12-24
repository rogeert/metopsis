package com.metopsis.engine;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Which jobs wait for which others. Holds only jobs that haven't ended. Guarded by the lock of the table. */
final class Dependencies {

    /** What each waiting job still needs. */
    private final Map<Job, Set<Job>> needs = new HashMap<>();

    /** The jobs that wait for each job, in the order of submission. */
    private final Map<Job, Set<Job>> neededBy = new HashMap<>();

    void add(Job job, Collection<Job> needed) {
        needs.put(job, new LinkedHashSet<>(needed));
        needed.forEach(other -> neededBy.computeIfAbsent(other, key -> new LinkedHashSet<>()).add(job));
    }

    boolean isWaiting(Job job) {
        return needs.containsKey(job);
    }

    Set<Job> waiting() {
        return Set.copyOf(needs.keySet());
    }

    boolean isNeeded(Job job) {
        return neededBy.containsKey(job);
    }

    /**
     * Forgets a job that has ended.
     *
     * @return the jobs that waited for it, whatever else they wait for
     */
    List<Job> remove(Job ended) {
        Set<Job> neededByIt = needs.remove(ended);
        if (neededByIt != null) {
            neededByIt.forEach(other -> unlink(neededBy, other, ended));
        }
        Set<Job> waitedForIt = neededBy.remove(ended);
        if (waitedForIt == null) {
            return List.of();
        }
        waitedForIt.forEach(other -> unlink(needs, other, ended));
        return List.copyOf(waitedForIt);
    }

    private static void unlink(Map<Job, Set<Job>> links, Job from, Job to) {
        Set<Job> others = links.get(from);
        others.remove(to);
        if (others.isEmpty()) {
            links.remove(from);
        }
    }
}
