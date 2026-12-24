package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Literal arguments on purpose: a test that used our constants would not notice a wrong one. */
class FFmpegCommandTest {

    private static final Input MOVIE = Input.of(Path.of("movie.mkv"));
    private static final Output COPY = Output.of(Path.of("copy.mkv")).copyVideo();

    @Test
    void rendersTheConversionExample() {
        FFmpegCommand command = FFmpegCommand.of(
                        MOVIE,
                        Output.of(Path.of("movie.mp4")).videoCodec(VideoCodec.H264).crf(23).audioCodec(AudioCodec.AAC))
                .overwrite();

        assertThat(command.arguments())
                .containsExactly(
                        "-hide_banner", "-nostats", "-loglevel", "level+info", "-progress", "pipe:1", "-y",
                        "-i", "file:movie.mkv",
                        "-c:v", "libx264", "-crf", "23", "-c:a", "aac", "file:movie.mp4");
    }

    @Test
    void rendersTheRawExample() {
        FFmpegCommand command =
                FFmpegCommand.raw("-i", "movie.mkv", "-vf", "scale=1280:-2", "-c:a", "copy", "small.mkv");

        assertThat(command.arguments())
                .containsExactly(
                        "-hide_banner", "-nostats", "-loglevel", "level+info", "-progress", "pipe:1", "-n",
                        "-i", "movie.mkv", "-vf", "scale=1280:-2", "-c:a", "copy", "small.mkv");
    }

    @Test
    void rendersSeveralInputsAndOutputs() {
        FFmpegCommand command = FFmpegCommand.of(
                        List.of(
                                MOVIE.duration(Duration.ofMillis(10_250)).startAt(Duration.ofSeconds(90)),
                                Input.of(Path.of("music.flac"))),
                        List.of(
                                Output.of(Path.of("video.mkv")).map(StreamType.VIDEO).copyVideo(),
                                Output.of(Path.of("music.ogg"))
                                        .map(1, StreamType.AUDIO)
                                        .audioCodec(AudioCodec.OPUS)
                                        .audioKbps(96)))
                .option("-filter_threads", "2");

        assertThat(command.arguments())
                .containsExactly(
                        "-hide_banner", "-nostats", "-loglevel", "level+info", "-progress", "pipe:1", "-n",
                        "-filter_threads", "2",
                        "-ss", "90", "-t", "10.25", "-i", "file:movie.mkv", "-i", "file:music.flac",
                        "-map", "0:v", "-c:v", "copy", "file:video.mkv",
                        "-map", "1:a", "-c:a", "libopus", "-b:a", "96k", "file:music.ogg");
    }

    @Test
    void takesMoreThanOneOutputForOneInput() {
        FFmpegCommand command = FFmpegCommand.of(MOVIE, Output.of("a.mkv"), Output.of("b.mkv"), Output.of("c.mkv"));

        assertThat(command.arguments()).endsWith("-i", "file:movie.mkv", "a.mkv", "b.mkv", "c.mkv");
    }

    @Test
    void appliesOverwriteAndOptionsToRawCommands() {
        FFmpegCommand command = FFmpegCommand.raw("-i", "a.mkv", "b.mkv").option("-shortest").overwrite();

        assertThat(command.arguments()).endsWith("pipe:1", "-y", "-shortest", "-i", "a.mkv", "b.mkv");
    }

    @Test
    void keepsCommandOptionsInOrder() {
        FFmpegCommand command = FFmpegCommand.of(MOVIE, COPY).option("-benchmark").option("-filter_threads", "2");

        assertThat(command.arguments()).containsSubsequence("-n", "-benchmark", "-filter_threads", "2", "-i");
    }

    @Test
    void isNotChangedByItsOwnMethods() {
        FFmpegCommand command = FFmpegCommand.of(MOVIE, COPY);
        List<String> before = command.arguments();

        command.overwrite();
        command.option("-benchmark");

        assertThat(command.arguments()).isEqualTo(before).isUnmodifiable();
    }

    @Test
    void keepsItsSettingsWhenAnotherIsAdded() {
        FFmpegCommand command = FFmpegCommand.of(MOVIE, COPY).overwrite().deleteOutputOnFailure();

        assertThat(command.option("-benchmark").deletesOutputOnFailure()).isTrue();
        assertThat(command.option("-benchmark").overwrites()).isTrue();
        assertThat(FFmpegCommand.of(MOVIE, COPY).deleteOutputOnFailure().overwrite()).isEqualTo(command);
    }

    @Test
    void isEqualToACommandWithTheSameArguments() {
        FFmpegCommand typed = FFmpegCommand.of(Input.of("a.mkv"), Output.of("b.mkv").copyVideo());
        FFmpegCommand raw = FFmpegCommand.raw("-i", "a.mkv", "-c:v", "copy", "b.mkv");

        assertThat(typed).isEqualTo(raw).hasSameHashCodeAs(raw).isNotEqualTo(raw.overwrite())
                .isNotEqualTo(raw.deleteOutputOnFailure());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "-y", "-n", "-progress", "-stats", "-nostats", "-loglevel",
                "-v", "-stdin", "-nostdin", "-y:v", "-loglevel:x"
            })
    void rejectsOptionsThatMetopsisSets(String reserved) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FFmpegCommand.raw("-i", "a.mkv", reserved, "b.mkv"))
                .withMessageContaining("\"" + reserved + "\" is set by Metopsis");
        assertThatIllegalArgumentException().isThrownBy(() -> FFmpegCommand.of(MOVIE, COPY).option(reserved));
        assertThatIllegalArgumentException().isThrownBy(() -> MOVIE.option(reserved));
        assertThatIllegalArgumentException().isThrownBy(() -> COPY.option(reserved));
    }

    @Test
    void namesTheMethodToUseInsteadOfAReservedOption() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FFmpegCommand.raw("-y", "-i", "a.mkv", "b.mkv"))
                .withMessageContaining("overwrite()");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-", "pipe:", "pipe:0", "pipe:1", "pipe:2", "pipe:01"})
    void rejectsStandardStreams(String stream) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FFmpegCommand.raw("-i", stream, "b.mkv"))
                .withMessageContaining("stdin, stdout and stderr");
        assertThatIllegalArgumentException().isThrownBy(() -> Input.of(stream));
        assertThatIllegalArgumentException().isThrownBy(() -> FFmpegCommand.of(MOVIE, Output.of(stream)));
    }

    @Test
    void allowsTheDashOnlyRightAfterTheNullFormatInRawCommands() {
        assertThat(FFmpegCommand.raw("-i", "a.mkv", "-f", "null", "-").arguments()).endsWith("-f", "null", "-");
        assertThat(FFmpegCommand.raw("-f", "null", "-").arguments()).endsWith("-n", "-f", "null", "-");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FFmpegCommand.raw("-i", "a.mkv", "-f", "null", "-an", "-"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> FFmpegCommand.raw("-i", "a.mkv", "-f", "null", "pipe:1"));
        assertThatIllegalArgumentException().isThrownBy(() -> FFmpegCommand.raw("null", "-"));
    }

    @Test
    void keepsReservedWordsThatAreOnlyValues() {
        assertThat(FFmpegCommand.of(MOVIE, COPY.option("-metadata", "-y")).arguments()).contains("-metadata", "-y");
    }

    @Test
    void rejectsIncompleteCommands() {
        assertThatIllegalArgumentException().isThrownBy(FFmpegCommand::raw);
        assertThatIllegalArgumentException().isThrownBy(() -> FFmpegCommand.of(List.of(), List.of(COPY)));
        assertThatIllegalArgumentException().isThrownBy(() -> FFmpegCommand.of(List.of(MOVIE), List.of()));
    }

    @Test
    void acceptsOptionsThatOnlyStartLikeAReservedOne() {
        FFmpegCommand command = FFmpegCommand.of(MOVIE, COPY.option("-vn").option("-b:v", "5M"));

        assertThat(command.arguments()).contains("-vn", "-b:v");
    }

    @Test
    void showsItsArgumentsAsText() {
        assertThat(FFmpegCommand.raw("-i", "a.mkv", "b.mkv"))
                .hasToString("-hide_banner -nostats -loglevel level+info -progress pipe:1 -n -i a.mkv b.mkv");
    }

    @Test
    void rejectsNullAtOnce() {
        assertThatNullPointerException().isThrownBy(() -> FFmpegCommand.raw("-i", null));
        assertThatNullPointerException().isThrownBy(() -> FFmpegCommand.of(MOVIE, COPY).option("-x", (String) null));
        assertThatNullPointerException().isThrownBy(() -> FFmpegCommand.of(null, COPY));
        assertThatNullPointerException().isThrownBy(() -> FFmpegCommand.of(MOVIE, COPY, (Output) null));
    }
}
