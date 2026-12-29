package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** What the percentage of a run is counted from. */
class ExpectedLengthTest {

    private static final Path TARGET = Path.of("out.mp4");
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration HOUR = Duration.ofHours(1);

    private static MediaInfo film(Optional<Duration> length) {
        MediaInfo film = Films.info(Films.video(0, 640, 360), Films.audio(1, 2, Map.of()));
        return new MediaInfo(film.input(), film.formatName(), length, film.sizeBytes(), film.bitRate(), film.streams(),
                film.chapters(), film.tags(), film.properties(), film.rawJson());
    }

    private static final MediaInfo FILM = film(Optional.of(MINUTE));

    @Test
    void isUnknownUntilItIsTold() {
        FFmpegCommand command = FFmpegCommand.of(FILM.input(), Output.of(TARGET));

        assertThat(command.expectedLength()).isEmpty();
        FFmpegCommand told = command.expectedLength(MINUTE);
        assertThat(told.overwrite().deleteOutputOnFailure().option("-stats_period", "1").expectedLength())
                .contains(MINUTE);
        assertThat(told.arguments()).isEqualTo(command.arguments());
        assertThat(told).isNotEqualTo(command).isEqualTo(command.expectedLength(MINUTE));
        assertThatIllegalArgumentException().isThrownBy(() -> command.expectedLength(Duration.ZERO));
    }

    @Test
    void recipesKnowIt() {
        assertThat(Recipes.audioOnly(FILM, Path.of("out.mp3")).expectedLength()).contains(MINUTE);
        assertThat(Recipes.trim(FILM, Duration.ofSeconds(10), Duration.ofSeconds(25), TARGET).expectedLength())
                .contains(Duration.ofSeconds(15));
        assertThat(Recipes.trimFast(FILM, Duration.ofSeconds(10), HOUR, Path.of("out.mkv")).expectedLength())
                .contains(Duration.ofSeconds(50));
        assertThat(Recipes.join(List.of(FILM, FILM), TARGET).expectedLength()).contains(Duration.ofMinutes(2));
        assertThat(Recipes.join(List.of(FILM, film(Optional.empty())), TARGET).expectedLength()).isEmpty();
        assertThat(Recipes.thumbnail(FILM, Path.of("out.jpg")).expectedLength()).isEmpty();
    }

    @Test
    void packagesCountWhatTheInputGives() {
        Path folder = Path.of("stream");
        Input input = FILM.input();

        assertThat(HlsPackage.of(FILM, folder).plan().length()).contains(MINUTE);
        assertThat(HlsPackage.of(input.startAt(Duration.ofSeconds(20)), FILM, folder).plan().length())
                .contains(Duration.ofSeconds(40));
        assertThat(HlsPackage.of(input.duration(Duration.ofSeconds(5)), FILM, folder).plan().length())
                .contains(Duration.ofSeconds(5));
        assertThat(HlsPackage.of(input.startAt(Duration.ofSeconds(20)).duration(MINUTE), FILM, folder).plan().length())
                .contains(Duration.ofSeconds(40));
        assertThat(HlsPackage.of(input.startAt(HOUR), FILM, folder).plan().length()).isEmpty();
        assertThat(HlsPackage.of(film(Optional.empty()), folder).plan().length()).isEmpty();
    }
}
