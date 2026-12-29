package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AudioFilterTest {

    private static final Output SOUND = Output.of(Path.of("out.m4a"));

    @Test
    void writesWhatFFmpegTakes() {
        assertThat(AudioFilter.normalizeLoudness())
                .hasToString("loudnorm=I=-16.0:TP=-1.5:LRA=11,aresample=48000")
                .isEqualTo(AudioFilter.normalizeLoudness(-16)).hasSameHashCodeAs(AudioFilter.normalizeLoudness(-16))
                .isNotEqualTo(AudioFilter.normalizeLoudness(-23));
        assertThat(AudioFilter.volume(-4.5)).hasToString("volume=-4.5dB");
        assertThat(AudioFilter.fadeIn(Duration.ofSeconds(2))).hasToString("afade=in:st=0:d=2");
        assertThat(AudioFilter.fadeOut(Duration.ofMillis(1500), Duration.ofSeconds(1)))
                .hasToString("afade=out:st=1.5:d=1");
    }

    @Test
    void addsUpInTheOrderOfTheCalls() {
        Output output = SOUND.audioFilter(AudioFilter.volume(3)).audioFilter(AudioFilter.of("highpass=f=80"));

        assertThat(output.arguments(1)).containsSequence("-af", "volume=3.0dB,highpass=f=80");
    }

    @Test
    void refusesWhatFFmpegWouldIgnore() {
        Output output = SOUND.audioFilter(AudioFilter.volume(3));

        assertRefused(output.copyAudio(), "audioFilter");
        assertRefused(output.option("-af", "aecho"), "-af");
        assertRefused(output.option("-filter:a:0", "aecho"), "-filter:a:0");
        assertThat(output.option("-filter:v", "hflip").arguments(1)).contains("-af");
    }

    private static void assertRefused(Output output, String message) {
        assertThatIllegalArgumentException().isThrownBy(() -> output.arguments(1)).withMessageContaining(message);
    }

    @ParameterizedTest
    @ValueSource(doubles = {-70.1, -4.9, Double.NaN})
    void refusesALoudnessThatFFmpegDoesNotTake(double lufs) {
        assertThatIllegalArgumentException().isThrownBy(() -> AudioFilter.normalizeLoudness(lufs))
                .withMessageContaining("-70.0 to -5.0");
    }

    @Test
    void refusesOtherImpossibleValues() {
        assertThatIllegalArgumentException().isThrownBy(() -> AudioFilter.volume(61));
        assertThatIllegalArgumentException().isThrownBy(() -> AudioFilter.fadeIn(Duration.ZERO));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> AudioFilter.fadeOut(Duration.ofSeconds(-1), Duration.ofSeconds(1)));
        assertThatIllegalArgumentException().isThrownBy(() -> AudioFilter.of(" "));
    }
}
