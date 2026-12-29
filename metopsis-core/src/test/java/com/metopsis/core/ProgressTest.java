package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

/** The blocks were written by FFmpeg 9.1. */
class ProgressTest {

    private final ProgressParser parser = new ProgressParser(Expected.NOTHING);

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
                        OptionalLong.of(118_094),
                        Optional.empty()));
    }

    @Test
    void leavesOutWhatAudioDoesNotHave() {
        assertThat(parse("total_size=27903\nout_time_us=3000000\nspeed=95.2x\nprogress=end"))
                .containsExactly(new Progress(
                        Duration.ofSeconds(3),
                        OptionalLong.empty(),
                        OptionalDouble.empty(),
                        OptionalDouble.of(95.2),
                        OptionalLong.of(27_903),
                        Optional.empty()));
    }

    @Test
    void leavesOutWhatIsNotAvailable() {
        assertThat(parse("frame=90\nfps=0.00\ntotal_size=N/A\nout_time_us=3003000\nspeed= 218x\nprogress=end"))
                .containsExactly(new Progress(
                        Duration.ofMillis(3003),
                        OptionalLong.of(90),
                        OptionalDouble.of(0),
                        OptionalDouble.of(218),
                        OptionalLong.empty(),
                        Optional.empty()));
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
                        OptionalLong.empty(),
                        Optional.empty()));
    }

    @Test
    void ignoresLinesItDoesNotKnow() {
        assertThat(parse("\nnonsense\nnew_key=1\nframe=abc\nout_time_us=5\nprogress=continue").getFirst().frame())
                .isEmpty();
    }

    @Test
    void tellsHowMuchIsLeft() {
        Progress progress = atSixSeconds(Duration.ofSeconds(12), "2.0x").orElseThrow();

        assertThat(progress.length()).contains(Duration.ofSeconds(12));
        assertThat(progress.percent()).hasValue(50);
        assertThat(progress.timeLeft()).contains(Duration.ofSeconds(3));
        assertThat(atSixSeconds(Duration.ofSeconds(12), "0.7x").orElseThrow().timeLeft())
                .contains(Duration.ofSeconds(9));
        assertThat(atSixSeconds(Duration.ofSeconds(4), "2x").orElseThrow().percent()).hasValue(100);
        assertThat(atSixSeconds(Duration.ofSeconds(4), "2x").orElseThrow().timeLeft()).contains(Duration.ZERO);
        assertThat(atSixSeconds(Duration.ofSeconds(Long.MAX_VALUE), "1x").orElseThrow().percent().orElseThrow())
                .isCloseTo(0, within(1.0));
    }

    private static Optional<Progress> atSixSeconds(Duration length, String speed) {
        ProgressParser parser = new ProgressParser(new Expected(Optional.of(length), OptionalDouble.empty()));
        parser.accept("out_time_us=6000000");
        parser.accept("speed=" + speed);
        return parser.accept("progress=continue");
    }

    /** FFmpeg 7 and 8 report the time of the last subtitle. */
    @Test
    void countsPicturesIfTheTimeIsHeldBack() {
        ProgressParser parser =
                new ProgressParser(new Expected(Optional.of(Duration.ofSeconds(12)), OptionalDouble.of(25)));
        List.of("out_time_us=2000000", "speed=1x", "frame=150").forEach(parser::accept);

        Progress progress = parser.accept("progress=continue").orElseThrow();

        assertThat(progress.time()).isEqualTo(Duration.ofSeconds(6));
        assertThat(progress.speed()).hasValue(3);
        assertThat(progress.percent()).hasValue(50);
        assertThat(progress.timeLeft()).contains(Duration.ofSeconds(2));
    }

    @Test
    void countsPicturesBeforeTheFirstSubtitle() {
        ProgressParser parser =
                new ProgressParser(new Expected(Optional.of(Duration.ofSeconds(12)), OptionalDouble.of(25)));
        List.of("out_time_us=N/A", "speed=N/A", "frame=150").forEach(parser::accept);

        Progress progress = parser.accept("progress=continue").orElseThrow();

        assertThat(progress.percent()).hasValue(50);
        assertThat(progress.speed()).isEmpty();
        assertThat(progress.timeLeft()).isEmpty();
    }

    @Test
    void countsNoMorePicturesThanThereAre() {
        ProgressParser parser =
                new ProgressParser(new Expected(Optional.of(Duration.ofSeconds(4)), OptionalDouble.of(25)));
        parser.accept("frame=150");

        assertThat(parser.accept("progress=continue").orElseThrow().time()).isEqualTo(Duration.ofSeconds(4));
    }

    @Test
    void neverGoesBack() {
        parser.accept("out_time_us=6000000");
        parser.accept("progress=continue");
        parser.accept("out_time_us=2000000");

        assertThat(parser.accept("progress=end").orElseThrow().time()).isEqualTo(Duration.ofSeconds(6));
    }

    @Test
    void doesNotGuessWhatIsLeft() {
        assertThat(at(Duration.ofSeconds(3)).percent()).isEmpty();
        assertThat(at(Duration.ofSeconds(3)).timeLeft()).isEmpty();
        assertThat(atSixSeconds(Duration.ofSeconds(12), "0x").orElseThrow().timeLeft()).isEmpty();
        assertThat(atSixSeconds(Duration.ofSeconds(12), "N/A").orElseThrow().timeLeft()).isEmpty();
    }

    @Test
    @SuppressWarnings("deprecation")
    void estimatesThePercentage() {
        Progress progress = at(Duration.ofSeconds(3));

        assertThat(progress.percentOf(Duration.ofSeconds(12))).isEqualTo(25);
        assertThat(progress.percentOf(Duration.ofSeconds(2))).isEqualTo(100);
        assertThat(at(Duration.ZERO).percentOf(Duration.ofSeconds(2))).isZero();
    }

    @Test
    @SuppressWarnings("deprecation")
    void rejectsAPercentageOfNothing() {
        assertThatIllegalArgumentException().isThrownBy(() -> at(Duration.ZERO).percentOf(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> at(Duration.ZERO).percentOf(Duration.ofSeconds(-1)));
    }

    private static Progress at(Duration time) {
        return new Progress(
                time, OptionalLong.empty(), OptionalDouble.empty(), OptionalDouble.empty(), OptionalLong.empty(),
                Optional.empty());
    }
}
