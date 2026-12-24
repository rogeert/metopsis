package com.metopsis.cli.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.TestMedia;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.FFmpegTask;
import com.metopsis.core.HlsPackage;
import com.metopsis.core.Input;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.Output;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobFailure;
import com.metopsis.engine.JobId;
import com.metopsis.engine.JobSnapshot;
import com.metopsis.engine.JobState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** With what core really says, so that a changed message there is noticed here. */
@Timeout(60)
class FailureReasonTest {

    @TempDir
    private Path folder;

    @Test
    void explainsThatAFileExists() throws Exception {
        FFmpeg ffmpeg = InstalledFFmpeg.orSkip();
        Path film = TestMedia.film(ffmpeg, folder.resolve("film.mkv"), "320x180", 3);
        Files.writeString(folder.resolve("s-1.png"), "mine");
        FFmpegCommand one = FFmpegCommand.of(Input.of(film), Output.of(folder.resolve("s-%d.png")));
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            assertThat(reason(engine, one)).isEqualTo("A file with this name exists");
            Files.writeString(folder.resolve("s-2.png"), "mine");
            assertThat(reason(engine, one)).isEqualTo("A file with this name exists");
        }
    }

    @Test
    void explainsWhyAFolderForStreamingFailed() throws Exception {
        FFmpeg ffmpeg = InstalledFFmpeg.orSkip();
        Path film = TestMedia.film(ffmpeg, folder.resolve("film.mkv"), "320x180", 3);
        MediaInfo media = ffmpeg.probe(film);
        HlsPackage hls = HlsPackage.of(film, media, folder.resolve("stream"));
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            Files.writeString(folder.resolve("stream"), "a file");
            assertThat(reason(engine, hls)).isEqualTo("A file with this name is in the way");

            Files.delete(folder.resolve("stream"));
            HlsPackage late = HlsPackage.of(
                    Input.of(film).startAt(Duration.ofMinutes(1)), media, folder.resolve("stream"));
            assertThat(reason(engine, late)).isEqualTo("The film gave no picture");
            assertThat(reason(engine, hls)).isEqualTo("A folder with this name exists");

            HlsPackage slow = HlsPackage.of(Input.of(film).option("-re"), media, folder.resolve("stream")).overwrite();
            try (AutoCloseable _ = ffmpeg.start(slow)) {
                assertThat(reason(engine, hls.overwrite())).isEqualTo("Another program is writing to this folder");
            }
            assertThat(reason(engine, HlsPackage.of(film, media, folder.resolve("none/stream"))))
                    .isEqualTo("The folder around it is gone");
        }
    }

    @Test
    void explainsThatAPictureIsTooSmallForTheGraphicsCard() throws Exception {
        FFmpeg ffmpeg = InstalledFFmpeg.orSkip();
        VideoEncoder card = InstalledFFmpeg.cardOrSkip(ffmpeg, VideoCodec.H264);
        Path film = TestMedia.film(ffmpeg, folder.resolve("film.mkv"), "96x54", 1);
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            JobSnapshot end = engine.submit("film", FFmpegCommand.of(
                    Input.of(film), Output.of(folder.resolve("new.mp4")).videoEncoder(card))).await();
            assertThat(FailureReason.of(end))
                    .isEqualTo("The picture is too small for the graphics card. Use the processor");
        }
    }

    /** The card logs the second line for almost every failure. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "OpenEncodeSessionEx failed: incompatible client key (21)|"
                + "The graphics card is busy. Try again later, or on the processor",
        "OpenEncodeSessionEx failed: unsupported device (2)|"
                + "The graphics card can't encode this film. Use the processor",
        "Frame dimensions are less than the minimum supported value.|"
                + "The picture is too small for the graphics card. Use the processor",
        "Some other reason|The graphics card can't encode this film. Use the processor"
    })
    void explainsWhatTheGraphicsCardRefuses(String error, String reason) {
        assertThat(FailureReason.of(failed(error, "No capable devices found", "Nothing was written into output file")))
                .isEqualTo(reason);
    }

    @Test
    void explainsThatNothingCameOut() {
        assertThat(FailureReason.of(failed("Nothing was written into output file, "
                + "because at least one of its streams received no packets.")))
                .isEqualTo("Nothing was found to write. The time may be too late");
    }

    private static JobSnapshot failed(String... errors) {
        return new JobSnapshot(
                new JobId(1), "film", Optional.empty(), JobState.FAILED, Optional.empty(), List.of(), 1, Optional.empty(),
                Instant.EPOCH, Optional.empty(), Optional.of(Instant.EPOCH),
                Optional.of(new JobFailure("FFmpeg failed.", OptionalInt.of(1))),
                List.of(errors));
    }

    private static String reason(JobEngine engine, FFmpegTask task) throws InterruptedException {
        return FailureReason.of(engine.submit("film", task).await());
    }
}
