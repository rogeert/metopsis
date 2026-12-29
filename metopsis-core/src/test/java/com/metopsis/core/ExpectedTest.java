package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExpectedTest {

    private static final Optional<Version> LATE = Version.parse("8.1");
    private static final Output FILM = Output.of(Path.of("b.mkv")).copyVideo();

    private static Optional<Duration> lengthOf(FFmpegCommand command, Optional<Version> ffmpeg) {
        return Expected.of(command.expectedLength(Duration.ofSeconds(9)), ffmpeg).length();
    }

    private static FFmpegCommand commandWith(Output output) {
        return FFmpegCommand.of(Input.of(Path.of("a.mkv")), output);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0:s", "1:s:0", "0:s?"})
    void hasNoLengthIfSubtitlesHoldBackTheTime(String streams) {
        FFmpegCommand command = FFmpegCommand.raw("-i", "a.mkv", "-map", streams, "b.mkv");

        assertThat(lengthOf(command, LATE)).isEmpty();
        assertThat(lengthOf(command, Version.parse("7.1.1"))).isEmpty();
        assertThat(lengthOf(command, Version.parse("6.1.1"))).isPresent();
        assertThat(lengthOf(command, Version.parse("9.1"))).isPresent();
        assertThat(lengthOf(command, Optional.empty())).isPresent();
    }

    @Test
    void knowsTheMethodsForSubtitles() {
        assertThat(lengthOf(commandWith(FILM.subtitleCodec(SubtitleCodec.SUBRIP)), LATE)).isEmpty();
        assertThat(lengthOf(commandWith(FILM.copySubtitles()), LATE)).isEmpty();
        assertThat(lengthOf(commandWith(FILM.map(Films.subtitles(2, "subrip"))), LATE)).isEmpty();
        assertThat(lengthOf(commandWith(FILM.map(StreamType.VIDEO).mapIfPresent(StreamType.SUBTITLE)), LATE)).isEmpty();
    }

    @Test
    void hasALengthWithoutSubtitles() {
        assertThat(lengthOf(commandWith(FILM), LATE)).isPresent();
        assertThat(lengthOf(commandWith(FILM.map(StreamType.VIDEO).map(0, StreamType.AUDIO)), LATE)).isPresent();
    }
}
