package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

/** The blocks were written by FFmpeg 9.1. */
class ProgressTest {

    private final ProgressParser parser = new ProgressParser();

    private List<Progress> parse(String text) {
        return text.lines().map(parser::accept).flatMap(Optional::stream).toList();
    }

    @Test
    void readsAVideoBlock() {
        assertThat(parse("""
                        frame=90
                        fps=59.94
                        stream_0_0_q=-1.0
                        bitrate= 314.9kbits/s
                        total_size=118094
                        out_time_us=3000000
                        out_time_ms=3000000
                        out_time=00:00:03.000000
                        dup_frames=0
                        drop_frames=0
                        speed=56.6x
                        progress=end
                        """))
                .containsExactly(new Progress(
                        Duration.ofSeconds(3),
                        OptionalLong.of(90),
                        OptionalDouble.of(59.94),
                        OptionalDouble.of(56.6),
                        OptionalLong.of(118_094)));
    }

    @Test
    void leavesOutWhatAudioDoesNotHave() {
        assertThat(parse("total_size=27903\nout_time_us=3000000\nspeed=95.2x\nprogress=end"))
                .containsExactly(new Progress(
                        Duration.ofSeconds(3),
                        OptionalLong.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.of(95.2),
                        OptionalLong.of(27_903)));
    }

    @Test
    void leavesOutWhatIsNotAvailable() {
        assertThat(parse("frame=90\nfps=0.00\ntotal_size=N/A\nout_time_us=3003000\nspeed= 218x\nprogress=end"))
                .containsExactly(new Progress(
                        Duration.ofMillis(3003),
                        OptionalLong.of(90),
                        OptionalDouble.of(0),
                        OptionalDouble.of(218),
                        OptionalLong.empty()));
        assertThat(parse("out_time_us=1\nspeed=N/A\nprogress=continue").getFirst().speed()).isEmpty();
    }

    @Test
    void reportsNothingBeforeThereIsATime() {
        assertThat(parse("frame=0\nout_time_us=N/A\nprogress=continue")).isEmpty();
        assertThat(parse("frame=0\nout_time_us=-21333\nprogress=continue")).isEmpty();
        assertThat(parse("frame=1\nout_time_us=40000\nprogress=continue")).hasSize(1);
    }

    @Test
    void keepsTheLastTimeButNothingElse() {
        parse("frame=5\nout_time_us=1000000\nprogress=continue");

        assertThat(parse("out_time_us=N/A\nprogress=end"))
                .containsExactly(new Progress(
                        Duration.ofSeconds(1),
                        OptionalLong.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.empty(),
                        OptionalLong.empty()));
    }

    @Test
    void ignoresLinesItDoesNotKnow() {
        assertThat(parse("\nnonsense\nnew_key=1\nframe=abc\nout_time_us=5\nprogress=continue").getFirst().frame())
                .isEmpty();
    }

    @Test
    void estimatesThePercentage() {
        Progress progress = at(Duration.ofSeconds(3));

        assertThat(progress.percentOf(Duration.ofSeconds(12))).isEqualTo(25);
        assertThat(progress.percentOf(Duration.ofSeconds(2))).isEqualTo(100);
        assertThat(at(Duration.ZERO).percentOf(Duration.ofSeconds(2))).isZero();
    }

    @Test
    void rejectsAPercentageOfNothing() {
        assertThatIllegalArgumentException().isThrownBy(() -> at(Duration.ZERO).percentOf(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> at(Duration.ZERO).percentOf(Duration.ofSeconds(-1)));
    }

    private static Progress at(Duration time) {
        return new Progress(
                time, OptionalLong.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalLong.empty());
    }
}
