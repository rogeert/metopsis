package com.metopsis.cli.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TimesTest {

    @ParameterizedTest
    @CsvSource({
        "0, PT0S, 0:00", "90, PT90S, 1:30", "90.5, PT90.5S, 1:30.5", "1:30, PT90S, 1:30", "' 1:5 ', PT65S, 1:05",
        "90:00, PT90M, 1:30:00", "1:02:03.5, PT1H2M3.5S, 1:02:03.5", "100:00:00, PT100H, 100:00:00",
        "0.000000001, PT0.000000001S, 0:00.000000001"
    })
    void readsAndWritesTimes(String typed, Duration time, String written) {
        assertThat(Times.parse(typed)).isEqualTo(time);
        assertThat(Times.write(time)).isEqualTo(written);
        assertThat(Times.parse(written)).isEqualTo(time);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", " ", "1,5", "-5", "1:60", "1:60:00", "1:2:3:4", "1:", ":30", "1:300", ".5", "5.", "1m", "PT5S", "1.5:30",
        "1:100:00", "999999999", "99999999999999999999", "0.0000000001", "\u0663"
    })
    void refusesAnythingElse(String typed) {
        assertThatIllegalArgumentException().isThrownBy(() -> Times.parse(typed))
                .withMessage("This isn't a time: " + typed
                        + ". Write 1:30 for one and a half minutes, or 90 for seconds.");
    }
}
