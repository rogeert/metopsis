package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** When the picture ends, from what ffprobe says about MP4, MPEG-TS and Matroska. The file lasts 10 seconds. */
class PictureEndTest {

    private static final Duration FILE = Duration.ofSeconds(10);

    private static Optional<Duration> end(
            Map<String, String> ofFile, Map<String, String> ofStream, Map<String, String> tags) {
        VideoStream video = new VideoStream(0, Optional.of("h264"), 320, 180, Rotation.NONE, OptionalDouble.of(25),
                Optional.empty(), OptionalLong.empty(), Set.of(), tags, ofStream);
        MediaInfo film = new MediaInfo(Input.of(Films.FILE), "any", Optional.of(FILE), OptionalLong.empty(),
                OptionalLong.empty(), List.of(video), List.of(), Map.of(), ofFile, "{}");
        return PictureEnd.of(film, video);
    }

    @Test
    void readsTheLengthOfTheStream() {
        assertThat(end(Map.of("start_time", "0.000000"), Map.of("start_time", "0.040000", "duration", "5.000000"), Map.of()))
                .contains(Duration.ofMillis(5040));
    }

    @Test
    void countsFromTheStartOfTheFile() {
        assertThat(end(Map.of("start_time", "1.458667"), Map.of("start_time", "1.480000", "duration", "5.000000"), Map.of()))
                .contains(Duration.ofNanos(5_021_333_000L));
    }

    @Test
    void readsTheTagOfMatroska() {
        assertThat(end(Map.of("start_time", "0.000000"), Map.of("start_time", "0.000000"),
                        Map.of("DURATION", "01:02:05.040000000")))
                .contains(Duration.ofMillis(3_725_040));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "soon", "00:00:00.000000000", "5.0", "99999999999999999999:00:00"})
    void takesTheLengthOfTheFileIfTheTagSaysNothing(String tag) {
        assertThat(end(Map.of(), Map.of("duration", "N/A"), Map.of("DURATION", tag))).contains(FILE);
        assertThat(end(Map.of(), Map.of(), Map.of())).contains(FILE);
    }
}
