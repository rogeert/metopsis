package com.metopsis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import com.metopsis.core.RunResult.Ending;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

@Timeout(60)
class RunIntegrationTest {

    private static final Duration LENGTH = Duration.ofSeconds(6);
    private static final Duration SHORT = Duration.ofMillis(400);

    private static FFmpeg ffmpeg;

    @TempDir
    private static Path folder;

    @TempDir
    private Path results;

    private final StartedProcesses processes = new StartedProcesses();

    @BeforeAll
    static void makeMovie() throws InterruptedException {
        ffmpeg = InstalledFFmpeg.get();
        InstalledFFmpeg.generate(
                folder,
                "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=6",
                "-f", "lavfi", "-i", "sine=duration=6",
                "-c:v", "mpeg2video", "-c:a", "flac", "-ac", "2", "movie.mkv");
    }

    /** Compared with {@link HlsPicture}, which works out the same in Java. */
    @ParameterizedTest
    @CsvSource({"1920x800,1", "400x300,1", "101x57,1", "720x576,16/15", "300x1200,1", "1281x721,1", "1280x720,1"})
    void fitsFilmsIntoTheBox(String size, String pixels) throws InterruptedException {
        Path film = results.resolve("film.mkv");
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", "color=size=" + size + ":rate=5:duration=1", "-vf",
                "setsar=" + pixels, "-c:v", "ffv1", film.toString()));
        MediaInfo info = ffmpeg.probe(film);
        for (HlsSize box : List.of(HlsSize.P720, HlsSize.P240)) {
            Path target = results.resolve(box + ".mkv");

            ffmpeg.run(FFmpegCommand.of(Input.of(film), Output.of(target).videoCodec(VideoCodec.H264)
                    .maxPictureSize(box.longSide(), box.shortSide())));

            VideoStream made = ffmpeg.probe(target).videoStreams().getFirst();
            assertThat(new HlsPicture.Dimensions(made.width(), made.height())).isEqualTo(
                    HlsPicture.of(info.videoStreams().getFirst(), Set.of(box)).getFirst().dimensions());
            assertThat(made.properties().get("sample_aspect_ratio")).isIn("1:1", null);
        }
    }

    /** Its box is turned too, although the file says 1280 x 720 and a rotation. */
    @Test
    void fitsATurnedFilm() throws InterruptedException {
        InstalledFFmpeg.generate(results, "-f", "lavfi", "-i", "color=size=1280x720:rate=5:duration=1", "-c:v",
                "libx264", "-preset", "ultrafast", "flat.mp4");
        InstalledFFmpeg.generate(results, "-display_rotation", "90", "-i", "flat.mp4", "-c", "copy", "turned.mp4");
        Path target = results.resolve("small.mp4");

        ffmpeg.run(FFmpegCommand.of(Input.of(results.resolve("turned.mp4")),
                Output.of(target).videoCodec(VideoCodec.H264).maxPictureSize(640, 360)));

        VideoStream made = ffmpeg.probe(target).videoStreams().getFirst();
        assertThat(made.width()).isEqualTo(360);
        assertThat(made.height()).isEqualTo(640);
    }

    @Test
    void makesARecordingSteady() throws InterruptedException {
        Path film = results.resolve("recording.mkv");
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", "testsrc2=size=128x72:rate=30:duration=4", "-vf",
                "select='lt(n,60)+not(mod(n,10))'", "-fps_mode", "vfr", "-c:v", "ffv1", film.toString()));
        Path target = results.resolve("steady.mp4");

        ffmpeg.run(FFmpegCommand.of(
                Input.of(film), Output.of(target).videoCodec(VideoCodec.H264).frameRate(30000 / 1001.0)));

        MediaInfo made = ffmpeg.probe(target);
        assertThat(made.videoStreams().getFirst().properties())
                .containsEntry("avg_frame_rate", "30000/1001").containsEntry("r_frame_rate", "30000/1001");
        assertThat(made.duration().orElseThrow()).isBetween(Duration.ofMillis(3700), Duration.ofMillis(4200));
    }

    private static Input movie() {
        return Input.of(folder.resolve("movie.mkv"));
    }

    /** Takes as long as playing the movie. */
    private static Input slowMovie() {
        return movie().option("-re");
    }

    private Output copyTo(String name) {
        return Output.of(results.resolve(name)).copyVideo().copyAudio();
    }

    @Test
    void convertsWithProgressThatEndsNearTheEnd() throws InterruptedException {
        List<Progress> updates = new CopyOnWriteArrayList<>();
        Path target = results.resolve("movie.mp4");

        RunResult result = ffmpeg.run(
                FFmpegCommand.of(
                        movie(), Output.of(target).videoCodec(VideoCodec.H264).crf(30).audioCodec(AudioCodec.AAC))
                        .expectedLength(LENGTH),
                updates::add);

        assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
        assertThat(updates).isNotEmpty().isSortedAccordingTo((a, b) -> a.time().compareTo(b.time()));
        assertThat(updates.getLast()).isEqualTo(result.lastProgress().orElseThrow());
        assertThat(updates.getLast().percent().orElseThrow()).isBetween(98.0, 100.0);
        MediaInfo converted = ffmpeg.probe(target);
        assertThat(converted.mayBe(Container.MP4)).isTrue();
        assertThat(converted.videoStreams().getFirst().hasCodec(VideoCodec.H264)).isTrue();
        assertThat(converted.audioStreams().getFirst().hasCodec(AudioCodec.AAC)).isTrue();
    }

    @Test
    void leavesAnExistingFileAlone() throws IOException, InterruptedException {
        Path target = Files.writeString(results.resolve("mine.mkv"), "precious");
        FFmpegCommand command = FFmpegCommand.of(movie(), copyTo("mine.mkv"));

        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(command))
                .withMessage(target + " already exists, so nothing was written."
                        + "\nCall overwrite() on the command to replace it, or choose another output.");
        assertThat(target).hasContent("precious");

        ffmpeg.run(command.overwrite());
        assertThat(ffmpeg.probe(target).streams()).hasSize(2);
    }

    /** On Windows, FFmpeg would otherwise write the parts to the working directory. */
    @Test
    void writesThePartsOfADashStreamNextToItsPlaylist() throws IOException, InterruptedException {
        Path playlist = results.resolve("film.mpd");

        ffmpeg.run(FFmpegCommand.of(movie(), Output.of(playlist).map(StreamType.VIDEO).videoCodec(VideoCodec.H264)));

        assertThat(results.resolve("init-stream0.m4s")).isNotEmptyFile();
        assertThat(results.resolve("chunk-stream0-00001.m4s")).isNotEmptyFile();
        assertThat(ffmpeg.probe(playlist).videoStreams()).hasSize(1);
    }

    @Test
    void leavesAPlayableFileAndNoProcessWhenStopped() throws InterruptedException {
        CountDownLatch written = new CountDownLatch(3);
        Path target = results.resolve("stopped.mp4");
        FFmpegCommand command = FFmpegCommand.of(
                slowMovie(), Output.of(target).videoCodec(VideoCodec.H264).audioCodec(AudioCodec.AAC));
        List<ProcessHandle> started;

        try (FFmpegRun run = ffmpeg.start(command, progress -> written.countDown())) {
            assertThat(written.await(20, TimeUnit.SECONDS)).isTrue();
            started = processes.now();
            run.stop();

            assertThat(run.await().ending()).isEqualTo(Ending.STOPPED);
        }

        assertThat(started).isNotEmpty().noneMatch(ProcessHandle::isAlive);
        assertThat(ffmpeg.probe(target).duration().orElseThrow()).isPositive().isLessThan(LENGTH);
    }

    @Test
    void canBeStoppedBeforeTheFirstFrame() throws InterruptedException {
        try (FFmpegRun run = ffmpeg.start(FFmpegCommand.of(slowMovie(), copyTo("early.mkv")))) {
            run.stop();

            assertThat(run.await().ending()).isIn(Ending.STOPPED, Ending.ABORTED);
        }
    }

    @Test
    void leavesNoProcessWhenClosed() {
        List<ProcessHandle> started;
        try (FFmpegRun run = ffmpeg.start(FFmpegCommand.of(slowMovie(), copyTo("closed.mkv")))) {
            started = processes.now();
            assertThat(run.isRunning()).isTrue();
        }

        assertThat(started).isNotEmpty().noneMatch(ProcessHandle::isAlive);
    }

    @Test
    void leavesNoProcessWhenRunIsInterrupted() throws InterruptedException {
        AtomicReference<List<ProcessHandle>> started = new AtomicReference<>();
        AtomicReference<Boolean> anyAlive = new AtomicReference<>();
        CountDownLatch written = new CountDownLatch(1);
        Thread running = Thread.ofPlatform().start(() -> {
            try {
                ffmpeg.run(FFmpegCommand.of(slowMovie(), copyTo("interrupted.mkv")), progress -> written.countDown());
            } catch (InterruptedException e) {
                anyAlive.set(started.get().stream().anyMatch(ProcessHandle::isAlive));
            }
        });
        assertThat(written.await(20, TimeUnit.SECONDS)).isTrue();
        started.set(processes.now());

        running.interrupt();
        running.join();

        assertThat(started.get()).isNotEmpty();
        assertThat(anyAlive.get()).isFalse();
    }

    @Test
    void takesOptionalStreamsOnlyIfTheyArePresent() throws InterruptedException {
        ffmpeg.run(FFmpegCommand.of(
                movie(),
                copyTo("audio.mkv").map(StreamType.AUDIO).mapIfPresent(StreamType.SUBTITLE)));
        ffmpeg.run(FFmpegCommand.of(
                movie(),
                copyTo("both.mkv").map(StreamType.AUDIO).mapIfPresent(StreamType.VIDEO)));

        assertThat(ffmpeg.probe(results.resolve("audio.mkv")).streams()).hasSize(1);
        assertThat(ffmpeg.probe(results.resolve("both.mkv")).streams()).hasSize(2);
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(FFmpegCommand.of(movie(), copyTo("no.mkv").map(StreamType.SUBTITLE))))
                .withMessageContaining("mapIfPresent(...)");
    }

    @Test
    void namesAMissingInput() {
        assertThatExceptionOfType(FFmpegFailedException.class)
                .isThrownBy(() -> ffmpeg.run(
                        FFmpegCommand.of(Input.of(folder.resolve("nothing.mkv")), copyTo("nothing.mkv"))))
                .withMessageContaining("nothing.mkv")
                .withMessageContaining("Check that the file and its folder exist");
    }

    @Test
    void passesQuotesOnToAFilter() throws InterruptedException {
        ffmpeg.run(FFmpegCommand.of(
                movie().duration(SHORT),
                Output.of(results.resolve("tagged.mkv"))
                        .copyVideo()
                        .copyAudio()
                        .option("-metadata", "title=say \"hi\" to a\\b\\")));

        assertThat(ffmpeg.probe(results.resolve("tagged.mkv")).tags()).containsEntry("title", "say \"hi\" to a\\b\\");
    }

    @Test
    void writesNothingWithTheNullFormat() throws InterruptedException {
        RunResult result = ffmpeg.run(FFmpegCommand.of(movie(), Output.of("-").option("-f", "null")));

        assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
        assertThat(result.lastProgress().orElseThrow().sizeBytes()).isEmpty();
        assertThat(results).isEmptyDirectory();
    }

    @Test
    void completesDamagedInputAndReportsItsErrors() throws IOException, InterruptedException {
        Path damaged = results.resolve("damaged.mkv");
        byte[] bytes = Files.readAllBytes(folder.resolve("movie.mkv"));
        for (int i = bytes.length / 3; i < bytes.length * 2 / 3; i += 97) {
            bytes[i] ^= 0x5A;
        }
        Files.write(damaged, bytes);

        RunResult result = ffmpeg.run(FFmpegCommand.of(Input.of(damaged), Output.of("-").option("-f", "null")));

        assertThat(result.ending()).isEqualTo(Ending.COMPLETED);
        assertThat(result.errors()).isNotEmpty();
    }

    @ParameterizedTest
    @EnumSource
    void encodesAndRecognisesEveryVideoCodec(VideoCodec codec) throws InterruptedException {
        Path target = results.resolve("video.mkv");
        runIfBuiltIn(Output.of(target).map(StreamType.VIDEO).videoCodec(codec), codec.encoder());

        assertThat(ffmpeg.probe(target).videoStreams().getFirst().hasCodec(codec)).isTrue();
    }

    @ParameterizedTest
    @EnumSource
    void encodesAndRecognisesEveryAudioCodec(AudioCodec codec) throws InterruptedException {
        Path target = results.resolve(codec == AudioCodec.ALAC ? "audio.mov" : "audio.mkv");
        runIfBuiltIn(Output.of(target).map(StreamType.AUDIO).audioCodec(codec), codec.encoder());

        assertThat(ffmpeg.probe(target).audioStreams().getFirst().hasCodec(codec)).isTrue();
    }

    private static void runIfBuiltIn(Output output, String encoder) throws InterruptedException {
        try {
            ffmpeg.run(FFmpegCommand.of(movie().duration(SHORT), output));
        } catch (FFmpegFailedException e) {
            assumeFalse(e.getMessage().contains("has no encoder called"), "this FFmpeg has no " + encoder);
            throw e;
        }
    }

    @Test
    void runsTheExamplesOfTheSpecification() throws IOException, InterruptedException {
        Files.copy(folder.resolve("movie.mkv"), results.resolve("movie.mkv"));
        Path log = results.resolve("examples.log");
        Process examples = new ProcessBuilder(FakeTool.java(UsageExamples.class, List.of()))
                .directory(results.toFile())
                .redirectErrorStream(true)
                .redirectOutput(log.toFile())
                .start();

        try {
            assertThat(examples.waitFor(Duration.ofSeconds(40))).isTrue();
        } finally {
            examples.destroyForcibly();
        }

        assertThat(log).content().contains("128x72", "2 channels", "%", "Written so far", "STOPPED");
        assertThat(examples.exitValue()).isZero();
        for (String file : List.of("movie.mp4", "phone.mp4", "small.mkv", "stopped.mp4", "movie-stream/master.m3u8")) {
            assertThat(ffmpeg.probe(results.resolve(file)).streams()).as(file).hasSize(2);
        }
    }
}
