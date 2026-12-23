package com.metopsis.cli.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.TestMedia;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.HlsPackage;
import com.metopsis.core.Input;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.Output;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import com.metopsis.engine.JobEngine;
import com.metopsis.engine.JobSnapshot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** With what core really says, so that a changed message there is noticed here. */
@Timeout(60)
class FailureReasonTest {

    @TempDir
    private Path folder;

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

    private static String reason(JobEngine engine, HlsPackage hls) throws InterruptedException {
        return FailureReason.of(engine.submit("film", hls).await());
    }
}
