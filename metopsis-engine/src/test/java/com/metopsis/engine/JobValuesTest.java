package com.metopsis.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import com.metopsis.core.Progress;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class JobValuesTest {

    private static final Optional<Instant> TIME = Optional.of(Instant.EPOCH);
    private static final Optional<Instant> NO_TIME = Optional.empty();
    private static final Optional<JobFailure> FAILURE = Optional.of(new JobFailure("text", OptionalInt.of(1)));
    private static final Optional<JobFailure> NO_FAILURE = Optional.empty();

    private static JobSnapshot snapshot(
            JobState state, Optional<Instant> started, Optional<Instant> finished, Optional<JobFailure> failure) {
        return snapshot(state, reasonOf(state), started, finished, failure);
    }

    private static JobSnapshot snapshot(
            JobState state, Optional<StopReason> reason, Optional<Instant> started, Optional<Instant> finished,
            Optional<JobFailure> failure) {
        return snapshot(state, reason, state == JobState.FAILED ? 1 : 0, started, finished, failure);
    }

    private static JobSnapshot snapshot(
            JobState state, Optional<StopReason> reason, int failedAttempts, Optional<Instant> started,
            Optional<Instant> finished, Optional<JobFailure> failure) {
        return new JobSnapshot(JobId.FIRST, "name", Optional.empty(), state, reason, List.of(), failedAttempts,
                Optional.empty(), Instant.EPOCH, started, finished, failure, List.of());
    }

    private static Optional<StopReason> reasonOf(JobState state) {
        return switch (state) {
            case STOPPING, STOPPED, ABORTED, CANCELLED -> Optional.of(StopReason.REQUESTED);
            case QUEUED, RUNNING, COMPLETED, FAILED -> Optional.empty();
        };
    }

    @Test
    void countsFromOneAndPrintsOnlyTheNumber() {
        assertThat(JobId.FIRST).isEqualTo(new JobId(1));
        assertThat(JobId.FIRST.next()).isEqualTo(new JobId(2)).hasToString("2");
        assertThatIllegalArgumentException().isThrownBy(() -> new JobId(0)).withMessageContaining("at least 1");
    }

    @Test
    void takesAnyKeyThatIsNotBlank() {
        assertThat(new JobKey("film-7")).hasToString("film-7");
        assertThatIllegalArgumentException().isThrownBy(() -> new JobKey(" ")).withMessageContaining("blank");
        assertThatNullPointerException().isThrownBy(() -> new JobKey(null));
    }

    @Test
    void requestsNeverChange() {
        JobRequest request = JobRequest.of("film", FakeRunner.command("film"));

        assertThat(request.withKey(new JobKey("7")).key()).contains(new JobKey("7"));

        assertThat(request.key()).isEmpty();
        JobRequest changed = request.withKey(new JobKey("7")).withPriority(JobPriority.HIGH).withKey(new JobKey("8"));
        assertThat(changed.key()).contains(new JobKey("8"));
        assertThat(changed.priority()).isEqualTo(JobPriority.HIGH);
        assertThat(request.priority()).isEqualTo(JobPriority.NORMAL);
        assertThat(changed.withTimeLimit(Duration.ofHours(2)).timeLimit()).contains(Duration.ofHours(2));
        assertThat(changed.withTimeLimit(Duration.ofHours(2)).withPriority(JobPriority.LOW).timeLimit()).isPresent();
        assertThat(changed.timeLimit()).isEmpty();
        assertThat(changed.withRetries(3, Duration.ZERO).withTimeLimit(Duration.ofHours(2)).retries().count())
                .isEqualTo(3);
        assertThatIllegalArgumentException().isThrownBy(() -> request.withRetries(-1, Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> request.withRetries(1, Duration.ofSeconds(-1)));
        for (Duration wrong : List.of(Duration.ZERO, Duration.ofSeconds(-1))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> request.withTimeLimit(wrong))
                    .withMessageContaining("above zero");
        }
        assertThatNullPointerException().isThrownBy(() -> request.withPriority(null));
        assertThatNullPointerException().isThrownBy(() -> request.withKey(null));
    }

    @Test
    void hasSensibleDefaults() {
        EngineSettings defaults = EngineSettings.defaults();
        assertThat(defaults.maxRunning()).isEqualTo(2);
        assertThat(defaults.keptFinished()).isEqualTo(100);

        EngineSettings changed = defaults.withMaxRunning(4).withKeptFinished(0);
        assertThat(changed.maxRunning()).isEqualTo(4);
        assertThat(changed.keptFinished()).isZero();
        assertThat(changed).isEqualTo(defaults.withKeptFinished(0).withMaxRunning(4)).isNotEqualTo(defaults);
    }

    @Test
    void rejectsImpossibleSettings() {
        EngineSettings settings = EngineSettings.defaults();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> settings.withMaxRunning(0))
                .withMessageContaining("maxRunning is 0");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> settings.withKeptFinished(-1))
                .withMessageContaining("Use 0 to keep no finished jobs");
    }

    /** Checks each value of a state both ways: as it must be, and the opposite. */
    @ParameterizedTest
    @EnumSource
    void acceptsOnlyValuesThatFitTheState(JobState state) {
        Optional<Instant> started = switch (state) {
            case QUEUED, CANCELLED -> NO_TIME;
            case RUNNING, STOPPING, COMPLETED, STOPPED, ABORTED, FAILED -> TIME;
        };
        Optional<Instant> finished = state.isFinished() ? TIME : NO_TIME;
        Optional<JobFailure> failure = state == JobState.FAILED ? FAILURE : NO_FAILURE;

        assertThat(snapshot(state, started, finished, failure).state()).isEqualTo(state);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> snapshot(state, started, finished.isEmpty() ? TIME : NO_TIME, failure))
                .withMessageContaining("finishedAt");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> snapshot(state, started, finished, failure.isEmpty() ? FAILURE : NO_FAILURE))
                .withMessageContaining("failure");
        Optional<StopReason> wrongReason =
                reasonOf(state).isEmpty() ? Optional.of(StopReason.REQUESTED) : Optional.empty();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> snapshot(state, wrongReason, started, finished, failure))
                .withMessageContaining("stopReason");
        if (state == JobState.FAILED) {
            assertThat(snapshot(state, NO_TIME, finished, failure).startedAt()).isEmpty();
        } else {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> snapshot(state, started.isEmpty() ? TIME : NO_TIME, finished, failure))
                    .withMessageContaining("startedAt");
        }
    }

    @Test
    void hasAFailureWhileItWaitsForAnotherAttempt() {
        assertThat(snapshot(JobState.QUEUED, Optional.empty(), 1, NO_TIME, NO_TIME, FAILURE).failedAttempts()).isOne();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> snapshot(JobState.QUEUED, Optional.empty(), 1, NO_TIME, NO_TIME, NO_FAILURE))
                .withMessageContaining("failure");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> snapshot(JobState.FAILED, Optional.empty(), 0, TIME, TIME, FAILURE))
                .withMessageContaining("0 failed attempts");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> snapshot(JobState.QUEUED, Optional.empty(), -1, NO_TIME, NO_TIME, NO_FAILURE));
    }

    @Test
    void needsABrokenDependencyForThatReason() {
        assertThatIllegalArgumentException().isThrownBy(() -> snapshot(
                JobState.CANCELLED, Optional.of(StopReason.DEPENDENCY), 0, NO_TIME, TIME, NO_FAILURE));
        assertThatIllegalArgumentException().isThrownBy(() -> new JobDependency(
                JobId.FIRST, "film", Optional.empty(), Optional.of(JobState.RUNNING)));
    }

    @Test
    void isEqualToASnapshotOfTheSameMoment() {
        JobSnapshot running = snapshot(JobState.RUNNING, TIME, NO_TIME, NO_FAILURE);

        assertThat(running).isEqualTo(snapshot(JobState.RUNNING, TIME, NO_TIME, NO_FAILURE))
                .hasSameHashCodeAs(snapshot(JobState.RUNNING, TIME, NO_TIME, NO_FAILURE))
                .isNotEqualTo(running.withProgress(new Progress(
                        Duration.ofSeconds(1), OptionalLong.empty(), OptionalDouble.empty(), OptionalDouble.empty(),
                        OptionalLong.empty(), Optional.empty())))
                .isNotEqualTo(running.stopping(StopReason.REQUESTED))
                .hasToString("Job 1 \"name\" is " + JobState.RUNNING);
    }

    @Test
    void copiesTheErrors() {
        List<String> errors = new ArrayList<>(List.of("first"));
        JobSnapshot snapshot = new JobSnapshot(
                JobId.FIRST, "name", Optional.empty(), JobState.COMPLETED, Optional.empty(), List.of(), 0,
                Optional.empty(), Instant.EPOCH, TIME, TIME, NO_FAILURE, errors);

        errors.clear();

        assertThat(snapshot.errors()).containsExactly("first").isUnmodifiable();
    }

    @Test
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> new JobFailure(null, OptionalInt.empty()));
        assertThatNullPointerException().isThrownBy(() -> new JobFailure("text", null));
        assertThatNullPointerException().isThrownBy(() -> snapshot(JobState.QUEUED, NO_TIME, NO_TIME, null));
    }
}
