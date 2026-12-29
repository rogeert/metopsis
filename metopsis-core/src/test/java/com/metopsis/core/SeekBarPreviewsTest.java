package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SeekBarPreviewsTest {

    private static final Path FOLDER = Path.of("previews");
    private static final VideoStream VIDEO = Films.video(0, 1920, 1080);

    private static MediaInfo film(Duration length, MediaStream... streams) {
        return new MediaInfo(Input.of(Path.of("film.mkv")), "matroska,webm", Optional.of(length), OptionalLong.empty(),
                OptionalLong.empty(), List.of(streams), List.of(), Map.of(), Map.of(), "{}");
    }

    private static SeekBarPreviews of(int seconds) {
        return SeekBarPreviews.of(film(Duration.ofSeconds(seconds), VIDEO), FOLDER);
    }

    @Test
    void readsOnlyKeyFramesUnlessAsked() {
        List<String> exact = List.of("-i", "file:film.mkv", "-map", "0:0", "-vf",
                "fps=1000/3000:start_time=0:eof_action=pass,scale=160:90,setsar=1,"
                        + "tpad=stop=-1:stop_mode=clone,tile=10x9",
                "-frames:v", "1", "-q:v", "5", "file:previews/sheet-%03d.jpg");

        assertThat(of(250).exact().arguments()).containsSubsequence(exact).doesNotContain("-skip_frame");
        assertThat(of(250).arguments()).containsSequence("-skip_frame", "nokey", "-i", "file:film.mkv")
                .containsSubsequence(exact);
    }

    @ParameterizedTest
    @CsvSource({
        "1, 1000, 1, 1x1", "7, 1000, 7, 7x1", "12, 1000, 12, 10x2", "100, 1000, 100, 10x10", "101, 2000, 51, 10x6",
        "1000, 10000, 100, 10x10", "7200, 10000, 720, 10x10"
    })
    void choosesHowManyByTheLength(int seconds, int interval, int pictures, String tile) {
        SeekBarPlan plan = of(seconds).plan();

        assertThat(plan.interval()).hasMillis(interval);
        assertThat(plan.pictures()).isEqualTo(pictures);
        assertThat(plan.sheets()).hasSize((pictures + 99) / 100);
        assertThat(String.join(" ", of(seconds).arguments())).contains(",tile=" + tile + " ");
    }

    @Test
    void saysWhichPictureBelongsToWhichTime() {
        MediaInfo film = film(Duration.ofMillis(252_345), VIDEO);

        String[] cues = SeekBarPreviews.of(film, FOLDER).interval(Duration.ofMillis(2500)).plan().webVtt()
                .split("\n\n");

        assertThat(cues).hasSize(102);
        assertThat(cues[0]).isEqualTo("WEBVTT");
        assertThat(cues[1]).isEqualTo("00:00:00.000 --> 00:00:02.500\nsheet-001.jpg#xywh=0,0,160,90");
        assertThat(cues[13]).isEqualTo("00:00:30.000 --> 00:00:32.500\nsheet-001.jpg#xywh=320,90,160,90");
        assertThat(cues[100]).isEqualTo("00:04:07.500 --> 00:04:10.000\nsheet-001.jpg#xywh=1440,810,160,90");
        assertThat(cues[101]).isEqualTo("00:04:10.000 --> 00:04:12.345\nsheet-002.jpg#xywh=0,0,160,90\n");
    }

    @Test
    void keepsTheShapeAndNeverMakesLarger() {
        assertThat(sizeOf(Films.video(0, 1920, 1080), 320)).isEqualTo("320x180");
        assertThat(sizeOf(Films.video(0, 1920, 1080, Rotation.CLOCKWISE_90, Map.of()), 160)).isEqualTo("160x284");
        assertThat(sizeOf(Films.video(0, 101, 57), 160)).isEqualTo("100x56");
        assertThat(sizeOf(Films.video(0, 720, 576, Rotation.NONE, Map.of("sample_aspect_ratio", "64:45")), 160))
                .isEqualTo("160x90");
    }

    private static String sizeOf(VideoStream video, int maxWidth) {
        SeekBarPlan plan = SeekBarPreviews.of(film(Duration.ofSeconds(9), video), FOLDER).maxWidth(maxWidth).plan();
        return plan.width() + "x" + plan.height();
    }

    @Test
    void refusesWhatCannotWork() {
        MediaInfo sound = film(Duration.ofSeconds(9), Films.audio(0, 2, Map.of()));
        MediaInfo endless = film(Duration.ZERO, VIDEO);

        assertThatIllegalArgumentException().isThrownBy(() -> SeekBarPreviews.of(sound, FOLDER))
                .withMessageContaining("only sound");
        assertThatIllegalArgumentException().isThrownBy(() -> SeekBarPreviews.of(endless, FOLDER))
                .withMessageContaining("length of film.mkv is unknown");
        assertThatIllegalArgumentException().isThrownBy(() -> of(9).interval(Duration.ofMillis(999)))
                .withMessageContaining("from 1 to 60 seconds");
        assertThatIllegalArgumentException().isThrownBy(() -> of(9).interval(Duration.ofSeconds(61)));
        assertThatIllegalArgumentException().isThrownBy(() -> of(9).maxWidth(15));
        assertThatIllegalArgumentException().isThrownBy(() -> of(9).maxWidth(321));
    }

    @Test
    void keepsOtherSettings() {
        SeekBarPreviews previews = of(9).interval(Duration.ofSeconds(2)).maxWidth(200).exact().overwrite()
                .deleteOutputOnFailure();

        assertThat(previews.plan().settings()).isEqualTo(new SeekBarPreviews.Settings(
                Optional.of(Duration.ofSeconds(2)), 200, true, true, true));
        assertThat(previews.maxWidth(200).interval(Duration.ofSeconds(2)).exact()).isEqualTo(previews)
                .hasSameHashCodeAs(previews).isNotEqualTo(of(9));
        assertThat(previews.webVtt()).isEqualTo(FOLDER.resolve("previews.vtt"));
    }
}
