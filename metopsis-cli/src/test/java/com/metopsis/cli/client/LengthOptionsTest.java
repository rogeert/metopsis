package com.metopsis.cli.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Settings;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** How long the results of recipes are, for the percentage. */
class LengthOptionsTest {

    private static MediaSummary lasting(Integer seconds) {
        return new MediaSummary(
                Optional.ofNullable(seconds).map(Duration::ofSeconds), Optional.empty(), 1, 0, 0, Optional.empty(),
                Optional.empty());
    }

    private static Optional<Duration> lengthOf(Settings settings, Integer... seconds) {
        return LengthOptions.lengthOfResult(
                settings, Arrays.stream(seconds).map(LengthOptionsTest::lasting).toList());
    }

    @ParameterizedTest
    @CsvSource({"2, 5, 10, 3", "2, 15, 10, 8", "2, , 10, 8", "2, 5, , 3", "2, , , ", "12, 15, 10, "})
    void aPartEndsWithTheFilm(int from, Integer to, Integer film, Integer expected) {
        Settings part = new Settings.Trim(
                Duration.ofSeconds(from), Optional.ofNullable(to).map(Duration::ofSeconds), Cut.EXACT,
                EncodeOn.PROCESSOR);

        assertThat(LengthOptions.lengthOfResult(part, List.of(lasting(film))))
                .isEqualTo(Optional.ofNullable(expected).map(Duration::ofSeconds));
    }

    @Test
    void joinedFilmsAreAsLongAsAllTogether() {
        Settings join = new Settings.Join(EncodeOn.PROCESSOR);

        assertThat(lengthOf(join, 10, 20, 10)).contains(Duration.ofSeconds(40));
        assertThat(lengthOf(join, 10, null, 10)).isEmpty();
    }

    @Test
    void picturesHaveNoLengthAndSoundHasThatOfTheFilm() {
        assertThat(lengthOf(new Settings.OnePicture(Optional.empty(), Optional.empty()), 10)).isEmpty();
        assertThat(lengthOf(new Settings.Pictures(5, Optional.empty()), 10)).isEmpty();
        assertThat(lengthOf(new Settings.Audio(), 10)).contains(Duration.ofSeconds(10));
    }
}
