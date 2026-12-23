package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class InputTest {

    private static final Input MOVIE = Input.of(Path.of("movie.mkv"));

    @Test
    void marksPathsAsFiles() {
        assertThat(Input.of(Path.of("-a b.mkv")).arguments()).containsExactly("-i", "file:-a b.mkv");
    }

    @Test
    void passesUrlsOnAsTheyAre() {
        assertThat(Input.of("https://example.com/a.mp4").arguments())
                .containsExactly("-i", "https://example.com/a.mp4");
    }

    @Test
    void writesOptionsBeforeTheInput() {
        Input input = MOVIE.option("-re")
                .option("-stream_loop", "2")
                .duration(Duration.ofSeconds(5))
                .startAt(Duration.ZERO);

        assertThat(input.arguments())
                .containsExactly("-ss", "0", "-t", "5", "-re", "-stream_loop", "2", "-i", "file:movie.mkv");
    }

    @ParameterizedTest
    @CsvSource({
        "PT1M30S, 90",
        "PT1M30.5S, 90.5",
        "PT0.000001S, 0.000001",
        "PT1.123456789S, 1.123456",
        "PT100S, 100",
        "PT27H46M40S, 100000"
    })
    void writesDurationsInSeconds(Duration duration, String expected) {
        assertThat(MOVIE.duration(duration).arguments()).startsWith("-t", expected);
        assertThat(MOVIE.startAt(duration).arguments()).startsWith("-ss", expected);
    }

    @Test
    void keepsTheLastValueOfASetting() {
        assertThat(MOVIE.startAt(Duration.ofSeconds(1)).startAt(Duration.ofSeconds(2)).arguments())
                .containsExactly("-ss", "2", "-i", "file:movie.mkv");
    }

    @Test
    void isNotChangedByItsOwnMethods() {
        MOVIE.startAt(Duration.ofSeconds(1));
        MOVIE.duration(Duration.ofSeconds(1));
        MOVIE.option("-re");

        assertThat(MOVIE.arguments()).containsExactly("-i", "file:movie.mkv");
    }

    @Test
    void isEqualIfItReadsTheSame() {
        assertThat(MOVIE.startAt(Duration.ofSeconds(1)))
                .isEqualTo(Input.of(Path.of("movie.mkv")).startAt(Duration.ofSeconds(1)))
                .hasSameHashCodeAs(Input.of(Path.of("movie.mkv")).startAt(Duration.ofSeconds(1)))
                .isNotEqualTo(MOVIE)
                .hasToString("-ss 1 -i file:movie.mkv");
    }

    @Test
    void rejectsImpossibleTimes() {
        assertThatIllegalArgumentException().isThrownBy(() -> MOVIE.startAt(Duration.ofMillis(-1)));
        assertThatIllegalArgumentException().isThrownBy(() -> MOVIE.duration(Duration.ZERO));
        assertThatIllegalArgumentException().isThrownBy(() -> MOVIE.duration(Duration.ofSeconds(-1)));
        assertThatIllegalArgumentException().isThrownBy(() -> MOVIE.duration(Duration.ofNanos(999)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "-", "re", " -re"})
    void rejectsWrongOptionNames(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> MOVIE.option(name));
    }

    @Test
    void rejectsAnInputHiddenInAnOption() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> MOVIE.option("-i", "other.mkv"))
                .withMessageContaining("Input.of");
    }

    @Test
    void rejectsMissingSources() {
        assertThatIllegalArgumentException().isThrownBy(() -> Input.of(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> Input.of(Path.of("")));
        assertThatNullPointerException().isThrownBy(() -> Input.of((Path) null));
        assertThatNullPointerException().isThrownBy(() -> Input.of((String) null));
    }
}
