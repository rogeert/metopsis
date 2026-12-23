package com.metopsis.cli.menu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TextsTest {

    @ParameterizedTest
    @CsvSource({"0, 1 s", "45, 45 s", "60, 1 min", "119, 2 min", "3600, 1 h", "3960, 1 h 6 min", "360000, 100 h"})
    void durations(long seconds, String text) {
        assertThat(Texts.duration(Duration.ofSeconds(seconds))).isEqualTo(text);
    }

    @ParameterizedTest
    @CsvSource({"0, 0:00", "45, 0:45", "3131, 52:11", "3600, 1:00:00", "36061, 10:01:01"})
    void positions(long seconds, String text) {
        assertThat(Texts.position(Duration.ofSeconds(seconds))).isEqualTo(text);
    }

    @ParameterizedTest
    @CsvSource({"7, 7 B", "1764078, 1.8 MB", "209214954, 209 MB", "999999, 1.0 MB", "4200000000, 4.2 GB"})
    void sizes(long bytes, String text) {
        assertThat(Texts.size(bytes)).isEqualTo(text);
    }

    @Test
    void shortensInTheMiddleAndCountsWideCharacters() {
        assertThat(Texts.shorten("a very long name of a film.mkv", 15)).hasSize(15).endsWith("film.mkv".substring(3));
        assertThat(Texts.width(Texts.shorten("你好你好你好你好你好", 9))).isLessThanOrEqualTo(9);
        assertThat(Texts.width(Texts.fit("你好", 9))).isEqualTo(9);
    }

    @Test
    void wrapsBetweenWords() {
        assertThat(Texts.wrap("one two three", 7)).containsExactly("one two", "three");
    }

    @Test
    void splitsOptionsLikeAWindowsUserExpects() {
        assertThat(OptionLine.split("-i  C:\\a\\b.png -vf \"a b\" \"\""))
                .containsExactly("-i", "C:\\a\\b.png", "-vf", "a b", "");
        assertThat(OptionLine.split(OptionLine.join(List.of("a b", "", "c")))).containsExactly("a b", "", "c");
        assertThatIllegalArgumentException().isThrownBy(() -> OptionLine.split("\"a"));
    }
}
