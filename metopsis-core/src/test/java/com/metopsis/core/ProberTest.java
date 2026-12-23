package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.core.FakeTool.Behaviour;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Path;
import java.text.ParseException;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class ProberTest {

    private static final Input TARGET = Input.of(Path.of("none.mkv"));

    private final Prober prober = new Prober(Path.of("ffprobe"));

    @Test
    void asksForEverythingAsJson() {
        assertThat(Prober.arguments("file:movie.mkv"))
                .containsExactly(
                        "-hide_banner", "-loglevel", "level+error", "-print_format", "json", "-show_format",
                        "-show_streams", "-show_chapters", "-i", "file:movie.mkv");
    }

    @Test
    void readsTheAnswer() throws InterruptedException {
        String json = "{\"format\":{\"format_name\":\"mp3\"}}";

        MediaInfo info = prober.read(TARGET, FakeTool.command(Behaviour.ECHO, json.split("(?<=:)")));

        assertThat(info.mayBe(Container.MP3)).isTrue();
        assertThat(info.input()).isEqualTo(TARGET);
    }

    @Test
    void namesTheFileTheReasonAndWhatToDo() {
        List<String> commandLine = FakeTool.command(Behaviour.PROBE_MISSING_FILE);

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> prober.read(TARGET, commandLine))
                .withMessageContaining("could not read file:none.mkv")
                .withMessageContaining("No such file or directory")
                .withMessageContaining("Check that the file and its folder exist")
                .satisfies(failure -> {
                    assertThat(failure.exitCode()).hasValue(1);
                    assertThat(failure.errors()).containsExactly("file:none.mkv: No such file or directory");
                    assertThat(failure.commandLine()).isEqualTo(commandLine);
                });
    }

    @Test
    void reportsAFailureWithoutAnyError() {
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> prober.read(TARGET, FakeTool.command(Behaviour.EXIT, "3")))
                .withMessageContaining("exit code 3");
    }

    @Test
    void reportsAnAnswerItCannotRead() {
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> prober.read(TARGET, FakeTool.command(Behaviour.ECHO, "{")))
                .withMessageContaining("could not understand")
                .withCauseInstanceOf(ParseException.class);
    }

    @Test
    void stopsAProbeThatTakesTooLong() {
        Prober impatient = new Prober(Path.of("ffprobe"), Duration.ofMillis(500));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> impatient.read(TARGET, FakeTool.command(Behaviour.QUIT_ON_Q)))
                .withMessageContaining("did not finish")
                .satisfies(failure -> assertThat(failure.exitCode()).isEmpty());
    }

    @Test
    void keepsItsFactsWhenAFailureIsSerialized() throws IOException, ClassNotFoundException {
        FFmpegFailedException failure =
                new FFmpegFailedException("text", OptionalInt.of(8), List.of("error"), List.of("ffmpeg", "-i"));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(failure);
        }

        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            FFmpegFailedException copy = (FFmpegFailedException) input.readObject();

            assertThat(copy.exitCode()).hasValue(8);
            assertThat(copy.errors()).containsExactly("error").isUnmodifiable();
            assertThat(copy.commandLine()).containsExactly("ffmpeg", "-i").isUnmodifiable();
        }
    }
}
