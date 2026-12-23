package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The lines were written by FFmpeg 9.1. */
class LogCollectorTest {

    private final LogCollector log = new LogCollector();

    private void read(String... lines) {
        for (String line : lines) {
            log.line(line);
        }
    }

    @Test
    void keepsErrorsAndNoticesFatalOnes() {
        read(
                "[in#0 @ 000001c004e137c0] [error] Error opening input: No such file or directory",
                "[error] Error opening input file nope.mkv.",
                "[fatal] Error opening input files: No such file or directory");

        assertThat(log.errors())
                .containsExactly(
                        "Error opening input: No such file or directory",
                        "Error opening input file nope.mkv.",
                        "Error opening input files: No such file or directory");
        assertThat(log.hasFatal()).isTrue();
    }

    @Test
    void treatsAnErrorAsLessThanFatal() {
        read("[h264 @ 0000016f1644c980] [error] error while decoding MB 18 9, bytestream -6");

        assertThat(log.errors()).hasSize(1);
        assertThat(log.hasFatal()).isFalse();
    }

    @Test
    void ignoresWarnings() {
        read("[aost#0:0/aac @ 000002b59c71e1c0] [warning] Discarding stream metadata 'DURATION'", "[info] [error] x");

        assertThat(log.errors()).isEmpty();
        assertThat(log.hasFatal()).isFalse();
    }

    @Test
    void addsALineWithoutLevelToTheMessageBeforeIt() {
        read(
                "[fatal] Stream map '' matches no streams.",
                "To ignore this, add a trailing '?' to the map.",
                "[warning] Something else",
                "that goes on");

        assertThat(log.errors())
                .containsExactly("Stream map '' matches no streams.", "To ignore this, add a trailing '?' to the map.");
    }

    @Test
    void ignoresTextBeforeTheFirstLevel() {
        read("something unexpected");

        assertThat(log.errors()).isEmpty();
        assertThat(log.hasFatal()).isFalse();
    }

    @Test
    void survivesALineFullOfBrackets() {
        read("[x] ".repeat(100_000));

        assertThat(log.errors()).isEmpty();
    }

    @Test
    void readsPanicAsFatal() {
        read("[panic] Out of memory");

        assertThat(log.hasFatal()).isTrue();
    }

    @Test
    void keepsOnlyTheLastFifty() {
        for (int i = 1; i <= 60; i++) {
            read("[error] " + i);
        }

        assertThat(log.errors()).hasSize(50).startsWith("11").endsWith("60");
    }
}
