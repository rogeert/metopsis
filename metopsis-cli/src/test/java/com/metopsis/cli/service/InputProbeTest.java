package com.metopsis.cli.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.Recipes;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the service says about inputs, with a real FFmpeg. */
@Timeout(60)
class InputProbeTest {

    @TempDir
    private Path folder;

    private FFmpeg ffmpeg;

    @BeforeEach
    void find() {
        ffmpeg = InstalledFFmpeg.orSkip();
    }

    private Path make(String name, String... options) throws Exception {
        Path file = folder.resolve(name);
        List<String> arguments = new ArrayList<>(List.of("-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=4", "-f",
                "lavfi", "-i", "sine=d=4:r=48000", "-shortest"));
        arguments.addAll(List.of(options));
        arguments.add(file.toString());
        ffmpeg.run(FFmpegCommand.raw(arguments.toArray(String[]::new)));
        return file;
    }

    /** Whatever is offered must work. */
    @ParameterizedTest
    @CsvSource({
        "a.mp4, libx264, .mp4", "a.MOV, libx264, .mov", "a.webm, libvpx, .webm", "a.avi, mpeg4, .mkv",
        "a.ts, libx264, ''", "a.mpg, mpeg2video, ''",
        "a.mp3, '', .mp3", "a.m4a, '', .m4a", "a.aac, '', .m4a", "a.opus, '', .opus",
        "a.wav, '', .wav", "a.flac, '', ''"
    })
    void offersAFastCutWhereItWorks(String name, String encoder, String ending) throws Exception {
        Path file = encoder.isEmpty() ? make(name, "-vn") : make(name, "-c:v", encoder, "-pix_fmt", "yuv420p");

        MediaSummary summary = new InputProbe(ffmpeg).summary(file.toString());

        assertThat(summary.fastCutEnding()).isEqualTo(Optional.of(ending).filter(text -> !text.isEmpty()));
        if (summary.fastCutEnding().isPresent()) {
            Path part = folder.resolve("part" + ending);
            ffmpeg.run(Recipes.trimFast(ffmpeg.probe(file), Duration.ofSeconds(1), Duration.ofSeconds(3), part));
            assertThat(part).isNotEmptyFile();
        }
    }

    @Test
    void tellsTheSizeAsItIsShown() throws Exception {
        Path film = make("film.mp4", "-c:v", "libx264", "-pix_fmt", "yuv420p");
        Path upright = folder.resolve("upright.mp4");
        ffmpeg.run(FFmpegCommand.raw(
                "-display_rotation", "90", "-i", film.toString(), "-c", "copy", upright.toString()));

        assertThat(new InputProbe(ffmpeg).summary(upright.toString()).picture())
                .contains(new MediaSummary.Frame(180, 320, false));
    }
}
