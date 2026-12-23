package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.FakeTool.Behaviour;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * Systems use process IDs again. Once our process has ended, Java also lists children of an older process with the same
 * ID. These tests make sure that such strangers are neither stopped nor waited for. The rules are in {@link
 * OwnProcessesTest}.
 */
@Timeout(30)
class StopSequenceTest {

    private static final String JAVA = "java";

    /** 128 and the number of the signal, as systems like Linux report it. */
    private static final int EXIT_AFTER_TERMINATE = 128 + 15;

    private Process stranger;

    @BeforeEach
    void startStranger() throws IOException {
        stranger = new ProcessBuilder(FakeTool.command(Behaviour.IGNORE_Q)).start();
        assertThat(stranger.getInputStream().read()).isPositive();
    }

    @AfterEach
    void stopStranger() throws InterruptedException {
        stranger.destroyForcibly().waitFor();
    }

    @Test
    void leavesStrangersAloneAfterTheProcessHasEnded() throws InterruptedException {
        assertStrangerSurvives(new ProcessWithStranger(0, Instant.EPOCH));
    }

    @Test
    void leavesStrangersAloneWhenTheProcessEndsDuringTheLookup() throws InterruptedException {
        assertStrangerSurvives(new ProcessWithStranger(2, Instant.EPOCH));
    }

    @Test
    void leavesAnOlderProcessAloneEvenWhileOursIsRunning() {
        StopSequence sequence = new StopSequence(new ProcessWithStranger(Integer.MAX_VALUE, Instant.MAX), JAVA);

        sequence.run(Duration.ZERO);

        assertThat(stranger.isAlive()).isTrue();
    }

    @Test
    void leavesAnotherProgramAlone() {
        StopSequence sequence = new StopSequence(new ProcessWithStranger(Integer.MAX_VALUE, Instant.EPOCH), "ffmpeg");

        sequence.run(Duration.ZERO);

        assertThat(stranger.isAlive()).isTrue();
    }

    private void assertStrangerSurvives(Process process) throws InterruptedException {
        StopSequence sequence = new StopSequence(process, JAVA);

        sequence.findDescendants();
        sequence.run(Duration.ZERO);
        sequence.awaitDescendants();

        assertThat(sequence.wasForced()).isFalse();
        assertThat(stranger.isAlive()).isTrue();
    }

    @Test
    void stopsWhatItFoundWhileTheProcessWasRunning() throws InterruptedException {
        StopSequence sequence = new StopSequence(new ProcessWithStranger(Integer.MAX_VALUE, Instant.EPOCH), JAVA);

        sequence.run(Duration.ZERO);
        sequence.awaitDescendants();

        assertThat(sequence.wasForced()).isTrue();
        // Not isAlive(): for some milliseconds more, Windows still says yes here.
        assertThat(stranger.waitFor(Duration.ofSeconds(5))).isTrue();
    }

    /** Windows has no gentle way to end a program, so Java leaves this step out there. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void terminatesAProcessThatIgnoresTheQuestionBeforeItKills() throws InterruptedException {
        StopSequence sequence = new StopSequence(stranger, JAVA);

        sequence.run(Duration.ofSeconds(2));

        assertThat(stranger.waitFor()).isEqualTo(EXIT_AFTER_TERMINATE);
        assertThat(sequence.wasRequested()).isTrue();
        assertThat(sequence.wasForced()).isFalse();
    }

    /** Lists the other process as its child. It ends after a number of lookups and questions whether it is alive. */
    private final class ProcessWithStranger extends Process {

        private int stepsToLive;
        private final Instant start;

        private ProcessWithStranger(int stepsToLive, Instant start) {
            this.stepsToLive = stepsToLive;
            this.start = start;
        }

        @Override
        public ProcessHandle.Info info() {
            return new StartOnly(start);
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            isAlive();
            return Stream.of(stranger.toHandle());
        }

        @Override
        public boolean isAlive() {
            boolean alive = stepsToLive > 0;
            stepsToLive = Math.max(0, stepsToLive - 1);
            return alive;
        }

        @Override
        public long pid() {
            return ProcessHandle.current().pid(); // the parent of the stranger
        }

        @Override
        public boolean supportsNormalTermination() {
            return false;
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public void destroy() {}

        @Override
        public Process destroyForcibly() {
            stepsToLive = 0;
            return this;
        }
    }

    /** What the system tells about a process, reduced to its start. */
    private record StartOnly(Instant start) implements ProcessHandle.Info {

        @Override
        public Optional<Instant> startInstant() {
            return Optional.of(start);
        }

        @Override
        public Optional<String> command() {
            return Optional.empty();
        }

        @Override
        public Optional<String> commandLine() {
            return Optional.empty();
        }

        @Override
        public Optional<String[]> arguments() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> totalCpuDuration() {
            return Optional.empty();
        }

        @Override
        public Optional<String> user() {
            return Optional.empty();
        }
    }
}
