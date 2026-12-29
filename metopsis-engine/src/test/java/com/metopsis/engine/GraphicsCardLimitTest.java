package com.metopsis.engine;

import static com.metopsis.engine.FakeRunner.awaitRunning;
import static com.metopsis.engine.FakeRunner.command;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class GraphicsCardLimitTest {

    private static final EngineSettings ONE_EACH = EngineSettings.defaults().withMaxRunning(1).withMaxOnGraphicsCard(1);

    private final FakeRunner runner = new FakeRunner();
    private JobEngine engine = runner.engine(ONE_EACH);

    @AfterEach
    void close() {
        runner.endAll();
        engine.close();
    }

    private Job submit(String name, boolean usesCard) {
        return engine.submit(JobRequest.of(name, command(name)).withGraphicsCard(usesCard));
    }

    private static JobState stateOf(Job job) {
        return job.snapshot().state();
    }

    @Test
    void eachHasItsOwnTurns() throws InterruptedException {
        Job card = submit("card", true);
        Job nextCard = submit("next-card", true);
        Job processor = submit("processor", false);
        Job nextProcessor = submit("next-processor", false);
        awaitRunning(card);
        awaitRunning(processor);

        assertThat(stateOf(nextCard)).isEqualTo(JobState.QUEUED);
        assertThat(stateOf(nextProcessor)).isEqualTo(JobState.QUEUED);
        runner.next("card").complete();
        awaitRunning(nextCard);
        assertThat(stateOf(nextProcessor)).isEqualTo(JobState.QUEUED);
    }

    @Test
    void aSourceCountsWhereItsJobDoes() throws InterruptedException {
        HeldSource source = new HeldSource();
        engine.submit(JobRequest.of("card", source).withGraphicsCard(true));
        source.awaitCall();
        Job nextCard = submit("next-card", true);
        Job processor = submit("processor", false);

        awaitRunning(processor);
        assertThat(stateOf(nextCard)).isEqualTo(JobState.QUEUED);
        source.giveTask(command("card"));
        runner.next("card").complete();
        awaitRunning(nextCard);
    }

    @Test
    void theMarkDoesNothingWithoutALimit() throws InterruptedException {
        engine = runner.engine(EngineSettings.defaults().withMaxRunning(1));
        Job card = submit("card", true);
        Job processor = submit("processor", false);

        awaitRunning(card);
        assertThat(stateOf(processor)).isEqualTo(JobState.QUEUED);
        runner.next().complete();
        awaitRunning(processor);
    }

    @Test
    void closingCancelsBothQueues() throws InterruptedException {
        submit("card", true);
        submit("processor", false);
        Job nextCard = submit("next-card", true);
        Job nextProcessor = submit("next-processor", false);

        engine.close();

        assertThat(stateOf(nextCard)).isEqualTo(JobState.CANCELLED);
        assertThat(stateOf(nextProcessor)).isEqualTo(JobState.CANCELLED);
        assertThat(engine.isClosed()).isTrue();
    }

    @Test
    void checksAndShowsTheLimit() {
        assertThatIllegalArgumentException().isThrownBy(() -> ONE_EACH.withMaxOnGraphicsCard(0))
                .withMessageContaining("graphics card");
        assertThat(ONE_EACH.maxOnGraphicsCard()).hasValue(1);
        assertThat(ONE_EACH).isNotEqualTo(EngineSettings.defaults().withMaxRunning(1))
                .hasToString("1 jobs at once, 1 more on the graphics card, 100 finished ones kept");
        assertThat(EngineSettings.defaults().maxOnGraphicsCard()).isEmpty();
    }
}
