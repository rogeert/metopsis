package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.OwnProcesses.Seen;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Starts and ends no process. */
class OwnProcessesTest {

    private static final Instant NOON = Instant.parse("2026-01-01T12:00:00Z");
    private static final Instant LOOKUP = NOON.plusSeconds(10);
    private static final String FFMPEG = "ffmpeg";
    private static final Seen ROOT = seen(100, NOON, 1);
    private static final Seen CHILD = seen(200, NOON.plusMillis(5), 100);

    private static Seen seen(long pid, Instant start, long parent) {
        return new Seen(pid, Optional.of(start), Optional.of(parent), Optional.of(FFMPEG), true);
    }

    private static Seen ended(Seen process) {
        return new Seen(process.pid(), process.start(), process.parentPid(), process.program(), false);
    }

    private static Seen withoutStart(Seen process) {
        return new Seen(process.pid(), Optional.empty(), process.parentPid(), process.program(), true);
    }

    private static Seen running(Seen process, String program) {
        return new Seen(process.pid(), process.start(), process.parentPid(), Optional.ofNullable(program), true);
    }

    private static List<Seen> proven(Seen root, Seen rootAfterLookup, Seen... found) {
        return OwnProcesses.proven(root, rootAfterLookup, List.of(found), LOOKUP);
    }

    @Test
    void provesChildrenOfARunningProcess() {
        Seen sameMoment = seen(201, NOON, 100);

        assertThat(proven(ROOT, ROOT, CHILD, sameMoment)).containsExactly(CHILD, sameMoment);
    }

    @Test
    void provesNothingOnceTheRootHasEnded() {
        assertThat(proven(ROOT, ended(ROOT), CHILD)).isEmpty();
    }

    @Test
    void provesNothingIfTheRootsNumberBelongsToAnotherProcess() {
        assertThat(proven(ROOT, seen(ROOT.pid(), NOON.plusSeconds(60), 1), CHILD)).isEmpty();
        assertThat(proven(ROOT, seen(101, NOON, 1), CHILD)).isEmpty();
    }

    @Test
    void leavesOutAnUnrelatedOlderProcess() {
        Seen older = seen(300, NOON.minusSeconds(3600), 100);

        assertThat(proven(ROOT, ROOT, older, CHILD)).containsExactly(CHILD);
    }

    @Test
    void provesNothingWithoutAStartTime() {
        assertThat(proven(ROOT, ROOT, withoutStart(CHILD))).isEmpty();
        assertThat(proven(ROOT, withoutStart(ROOT), CHILD)).isEmpty();
        assertThat(proven(withoutStart(ROOT), withoutStart(ROOT), CHILD)).isEmpty();
    }

    @Test
    void provesGrandchildrenThroughTheirParentInAnyOrder() {
        Seen grandchild = seen(150, NOON.plusMillis(9), CHILD.pid());

        assertThat(proven(ROOT, ROOT, grandchild, CHILD)).containsExactly(grandchild, CHILD);
    }

    @Test
    void leavesOutAProcessThatIsOlderThanItsParent() {
        Seen older = seen(150, NOON.plusMillis(1), CHILD.pid());

        assertThat(proven(ROOT, ROOT, CHILD, older)).containsExactly(CHILD);
    }

    @Test
    void leavesOutAProcessWithoutAProvenParent() {
        Seen orphan = seen(150, NOON.plusMillis(9), 999);
        Seen noParent = new Seen(151, orphan.start(), Optional.empty(), orphan.program(), true);

        assertThat(proven(ROOT, ROOT, orphan, noParent)).isEmpty();
    }

    @Test
    void leavesOutAnotherProgram() {
        assertThat(proven(ROOT, ROOT, running(CHILD, "asus_framework"), running(CHILD, null))).isEmpty();
    }

    @Test
    void leavesOutAProcessFromTheFutureBecauseTheClockWasSetBack() {
        assertThat(proven(ROOT, ROOT, seen(200, LOOKUP.plusSeconds(1), 100))).isEmpty();
        assertThat(proven(ROOT, ROOT, seen(200, LOOKUP, 100))).hasSize(1);
    }

    @Test
    void doesNotEndAnotherProgram() {
        Seen other = running(CHILD, "asus_framework");

        assertThat(OwnProcesses.mayEnd(ROOT, CHILD, other)).isFalse();
        assertThat(OwnProcesses.mayEnd(ROOT, other, other)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"ffmpeg, ffmpeg", "ffmpeg.exe, ffmpeg", "FFmpeg.EXE, ffmpeg", "/opt/ffmpeg/bin/ffmpeg, ffmpeg"})
    void comparesProgramsByTheirFileName(String executable, String expected) {
        assertThat(OwnProcesses.programName(executable)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/", ".exe", "ffmpeg\0"})
    void findsNoProgramInAnUnusableName(String executable) {
        assertThat(OwnProcesses.programName(executable)).isEmpty();
    }

    @Test
    void neverCountsTheRootAsItsOwnChild() {
        assertThat(proven(ROOT, ROOT, ROOT)).isEmpty();
    }

    @Test
    void endsAProvenProcessThatIsStillTheSame() {
        assertThat(OwnProcesses.mayEnd(ROOT, CHILD, CHILD)).isTrue();
    }

    @Test
    void doesNotEndAProcessThatGotTheNumberLater() {
        assertThat(OwnProcesses.mayEnd(ROOT, CHILD, seen(CHILD.pid(), NOON.plusSeconds(60), 100))).isFalse();
        assertThat(OwnProcesses.mayEnd(ROOT, CHILD, seen(201, CHILD.start().orElseThrow(), 100))).isFalse();
    }

    @Test
    void doesNotEndAProcessThatHasEndedOrHidesItsStart() {
        assertThat(OwnProcesses.mayEnd(ROOT, CHILD, ended(CHILD))).isFalse();
        assertThat(OwnProcesses.mayEnd(ROOT, CHILD, withoutStart(CHILD))).isFalse();
        assertThat(OwnProcesses.mayEnd(ROOT, withoutStart(CHILD), withoutStart(CHILD))).isFalse();
        assertThat(OwnProcesses.mayEnd(withoutStart(ROOT), CHILD, CHILD)).isFalse();
    }

    @Test
    void doesNotEndAnOlderProcessEvenIfItWasTakenForProven() {
        Seen older = seen(300, NOON.minusSeconds(1), 100);

        assertThat(OwnProcesses.mayEnd(ROOT, older, older)).isFalse();
    }
}
