package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.FakeTool.Behaviour;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

@Timeout(60)
class ShutdownTest {

    @ParameterizedTest
    @EnumSource(names = {"QUIT_ON_Q", "IGNORE_Q_WITH_CHILD"})
    void leavesNoProcessWhenTheJvmExits(Behaviour behaviour) throws IOException, InterruptedException {
        assertNothingIsLeft(behaviour, behaviour.name());
    }

    @Test
    void doesNotKeepTheJvmAliveWhenMainReturns() throws IOException, InterruptedException {
        assertNothingIsLeft(Behaviour.QUIT_ON_Q, Behaviour.QUIT_ON_Q.name(), "return");
    }

    /** Otherwise the segments of a package that should be encrypted would stay readable. */
    @ParameterizedTest
    @CsvSource({"false, " + ExitingLastStep.FINISHED, "true, " + ExitingLastStep.CLEANED_UP})
    void waitsForTheLastStep(String isEndless, String last) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(FakeTool.java(ExitingLastStep.class, List.of()));
        command.add(isEndless);
        Process host = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();

        assertThat(host.inputReader().lines()).contains(last);
        assertThat(host.waitFor()).isZero();
    }

    private static void assertNothingIsLeft(Behaviour behaviour, String... arguments)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(FakeTool.java(ExitingHost.class, List.of()));
        command.addAll(List.of(arguments));
        Process host = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        List<String> lines = host.inputReader().lines().toList();

        assertThat(host.waitFor()).isZero();
        assertThat(lines).contains(ExitingHost.REFUSED);
        List<Long> started = lines.stream()
                .filter(line -> !line.equals(ExitingHost.REFUSED))
                .map(Long::valueOf)
                .toList();
        assertThat(started).hasSize(behaviour == Behaviour.QUIT_ON_Q ? 1 : 2);
        assertThat(started).noneMatch(pid -> ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }
}
