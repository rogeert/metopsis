package com.metopsis.engine;

import static com.metopsis.engine.JobState.ABORTED;
import static com.metopsis.engine.JobState.CANCELLED;
import static com.metopsis.engine.JobState.COMPLETED;
import static com.metopsis.engine.JobState.FAILED;
import static com.metopsis.engine.JobState.QUEUED;
import static com.metopsis.engine.JobState.RUNNING;
import static com.metopsis.engine.JobState.STOPPED;
import static com.metopsis.engine.JobState.STOPPING;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JobStateTest {

    /** The table of the specification. */
    private static final Map<JobState, Set<JobState>> TRANSITIONS = Map.of(
            QUEUED, Set.of(RUNNING, CANCELLED, FAILED),
            RUNNING, Set.of(QUEUED, STOPPING, COMPLETED, STOPPED, ABORTED, FAILED),
            STOPPING, Set.of(STOPPED, ABORTED, COMPLETED, FAILED));

    @Test
    void allowsExactlyTheTransitionsOfTheSpecification() {
        for (JobState from : JobState.values()) {
            for (JobState to : JobState.values()) {
                assertThat(from.canBecome(to))
                        .as("%s to %s", from, to)
                        .isEqualTo(TRANSITIONS.getOrDefault(from, Set.of()).contains(to));
            }
        }
    }

    @Test
    void knowsTheFinishedStates() {
        assertThat(JobState.values())
                .filteredOn(JobState::isFinished)
                .containsExactly(COMPLETED, STOPPED, ABORTED, CANCELLED, FAILED);
    }
}
