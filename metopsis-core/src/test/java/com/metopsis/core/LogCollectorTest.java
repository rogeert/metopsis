package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.core.LogLine.Level;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.Logger;

/** The lines were written by FFmpeg 9.1. */
@Timeout(60)
class LogCollectorTest {

    private final LogCollector log = new LogCollector(Secrets.of(List.of(
            "ffmpeg", "-encryption_key", "geheimnichthex", "-i", "http://me:geh'eim@host/a.mp4")));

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
    void keepsEachLineWithItsLevelAndComponent() {
        read(
                "[libx264 @ 000002b13be9eb00] [info] using SAR=1/1",
                "[info]   Stream #0:0: Video: h264   ",
                "[info] ",
                "[warning] Something",
                "that goes on",
                "[fatal] The end");

        assertThat(log.lines()).extracting(LogLine::number).containsExactly(1L, 2L, 3L, 4L, 5L);
        assertThat(log.lines()).extracting(LogLine::level).containsExactly(
                Level.INFO, Level.INFO, Level.WARNING, Level.WARNING, Level.ERROR);
        assertThat(log.lines()).extracting(LogLine::text).containsExactly(
                "[libx264 @ 000002b13be9eb00] using SAR=1/1", "  Stream #0:0: Video: h264", "Something",
                "that goes on", "The end");
    }

    /** A film can have any title. FFmpeg writes a colon before each of its lines. */
    @Test
    void isNotFooledByATitle() {
        read("[info]     title           : one", "[info]                     : [fatal] two");

        assertThat(log.hasFatal()).isFalse();
        assertThat(log.errors()).isEmpty();
    }

    @Test
    void keepsTheBeginningAndTheEndOfALongLog() {
        for (int i = 1; i <= 1000; i++) {
            read("[info] " + i);
        }

        assertThat(log.lines()).hasSize(500);
        assertThat(log.lines().get(99).number()).isEqualTo(100);
        assertThat(log.lines().get(100).number()).isEqualTo(601);
        assertThat(log.lines().getLast().text()).isEqualTo("1000");
    }

    @Test
    void cutsVeryLongLinesButNoCharacter() {
        read("[info] " + "x".repeat(1000), "[info] " + "x".repeat(1001), "[info] " + "x".repeat(999) + "\uD83C\uDFAC");

        assertThat(log.lines()).extracting(LogLine::text)
                .containsExactly("x".repeat(1000), "x".repeat(1000) + "...", "x".repeat(999) + "...");
    }

    @Test
    void hidesSecretsEverywhere() {
        read("[in#0 @ 0x1] [error] Error opening input file http://me:geheim@host/a.m3u8?token=geheim");

        assertThat(log.errors()).containsExactly("Error opening input file http://***@host/a.m3u8?token=***");
        assertThat(log.lines().toString()).doesNotContain("geheim");
    }

    /** FFmpeg repeats what is in its command line, and its lines can't always show where an address ends. */
    @Test
    void hidesTheSecretsOfItsOwnCommandLine() {
        read(
                "[error] Error setting option encryption_key to value geheimnichthex.",
                "[error] Error setting option passphrase to value abc.",
                "[error] Error opening input file http://me:geh'eim@host/a.mp4.",
                "[error] Error opening 'http://me:geh'eim@host/a.mp4' now");

        assertThat(log.errors()).containsExactly(
                "Error setting option encryption_key to value ***", "Error setting option passphrase to value ***",
                "Error opening input file http://***@host/a.mp4.", "Error opening 'http://***@host/a.mp4' now");
    }

    /** With DEBUG, a console in which somebody selects text holds up the logger. */
    @Test
    @Timeout(60)
    void canBeReadWhileTheLoggerHangs() throws Exception {
        CountDownLatch logging = new CountDownLatch(1);
        CountDownLatch goOn = new CountDownLatch(1);
        LogCollector hanging = new LogCollector(Secrets.NONE, logger((level, line) -> {
            logging.countDown();
            goOn.await();
        }));
        Thread writer = Thread.ofPlatform().start(() -> hanging.line("[error] one"));
        try {
            assertThat(logging.await(20, TimeUnit.SECONDS)).isTrue();
            assertThat(CompletableFuture.supplyAsync(hanging::errors).get(20, TimeUnit.SECONDS))
                    .containsExactly("one");
        } finally {
            goOn.countDown();
            writer.join();
        }
    }

    @Test
    void logsWarningsAsDebugAndTheRestAsTrace() {
        List<String> logged = new ArrayList<>();
        LogCollector collector = new LogCollector(Secrets.NONE, logger((level, line) -> logged.add(level + line)));

        List.of("[error] one", "[warning] two", "[info] three http://a:b@c").forEach(collector::line);

        assertThat(logged).containsExactly("debug[error] one", "debug[warning] two", "trace[info] three http://***@c");
    }

    /** Users write this name in their settings. */
    @Test
    void hasALoggerOfItsOwn() {
        assertThat(log.logger().getName()).isEqualTo("com.metopsis.ffmpeg");
    }

    private interface Logged {
        void line(String level, String line) throws Exception;
    }

    private static Logger logger(Logged logged) {
        return (Logger) Proxy.newProxyInstance(
                Logger.class.getClassLoader(), new Class<?>[] {Logger.class}, (proxy, method, arguments) -> {
                    logged.line(method.getName(), String.valueOf(arguments[1]));
                    return null;
                });
    }

    @Test
    void keepsOnlyTheLastFifty() {
        for (int i = 1; i <= 60; i++) {
            read("[error] " + i);
        }

        assertThat(log.errors()).hasSize(50).startsWith("11").endsWith("60");
    }
}
