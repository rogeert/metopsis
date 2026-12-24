package com.metopsis.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.abort;

import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import com.metopsis.core.FFmpegUnavailableException;
import com.metopsis.core.HlsPackage;
import com.metopsis.core.MediaInfo;
import com.metopsis.core.MediaStream;
import com.metopsis.core.Recipes;
import com.metopsis.core.SubtitleStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** With the FFmpeg on this computer. Skipped without it, or failed with {@code -Dmetopsis.requireFFmpeg=true}. */
@Timeout(90)
class RealEngineTest {

    private static FFmpeg ffmpeg;

    @TempDir
    private Path folder;

    private final Set<ProcessHandle> before = ProcessHandle.current().descendants().collect(Collectors.toSet());

    @BeforeAll
    static void findFFmpeg() {
        try {
            ffmpeg = FFmpeg.find();
        } catch (FFmpegUnavailableException e) {
            if (Boolean.getBoolean("metopsis.requireFFmpeg")) {
                throw e;
            }
            abort("needs FFmpeg: " + e.getMessage());
        }
    }

    /** Only looks; a test never ends a process. */
    @AfterEach
    void nothingIsLeft() {
        assertThat(started()).isEmpty();
    }

    /** Makes a short film. */
    private static FFmpegCommand quick(String target) {
        return FFmpegCommand.raw(
                "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=1",
                "-f", "lavfi", "-i", "sine=duration=1",
                "-c:v", "mpeg2video", "-c:a", "flac", target);
    }

    /** Makes a film in as much time as playing it takes, which is longer than any test. */
    static FFmpegCommand slow(String target) {
        return FFmpegCommand.raw(
                "-re", "-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=300", "-c:v", "mpeg2video", target);
    }

    private String file(String name) {
        return folder.resolve(name).toString();
    }

    private List<ProcessHandle> started() {
        return ProcessHandle.current().descendants().filter(process -> !before.contains(process)).toList();
    }

    @Test
    void completesAJob() throws InterruptedException {
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            JobSnapshot end = engine.submit("film", quick(file("film.mkv"))).await();

            assertThat(end.state()).isEqualTo(JobState.COMPLETED);
            assertThat(end.progress()).isPresent();
            assertThat(started()).isEmpty();
        }
        assertThat(ffmpeg.probe(folder.resolve("film.mkv")).streams()).hasSize(2);
    }

    @Test
    void explainsAFailure() throws InterruptedException {
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            JobSnapshot end = engine.submit("bad", FFmpegCommand.raw("-i", file("no.mkv"), file("out.mkv"))).await();

            assertThat(end.state()).isEqualTo(JobState.FAILED);
            assertThat(end.failure().orElseThrow().message()).contains("no.mkv", "Check that the file");
            assertThat(end.failure().orElseThrow().exitCode()).isPresent();
            assertThat(end.errors()).isNotEmpty();
        }
    }

    /** No system can pass on a null character, so starting fails. */
    @Test
    void failsAJobThatCannotBeStarted() throws InterruptedException {
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            JobSnapshot end = engine.submit("bad", FFmpegCommand.raw("-i", "a\0b", file("out.mkv"))).await();

            assertThat(end.state()).isEqualTo(JobState.FAILED);
            assertThat(end.startedAt()).isEmpty();
            assertThat(end.failure().orElseThrow().message()).contains("Could not start");
            assertThat(end.failure().orElseThrow().exitCode()).isEmpty();
        }
    }

    @Test
    void makesAnHlsPackageAsOneJob() throws InterruptedException {
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            HlsPackage hls = packageOf("film.mkv", engine);
            JobSnapshot end = engine.submit("package", hls).await();

            assertThat(end.state()).isEqualTo(JobState.COMPLETED);
            // FFmpeg 6.1 ends at 0.998 seconds here.
            assertThat(end.progress().orElseThrow().time()).isCloseTo(Duration.ofSeconds(1), Duration.ofMillis(25));
            assertThat(hls.masterPlaylist()).isRegularFile();
        }
    }

    /** One problem with a folder must not hold up the others. */
    @Test
    void goesOnAfterAPackageThatCannotBeMade() throws Exception {
        try (JobEngine engine = JobEngine.create(ffmpeg, EngineSettings.defaults().withMaxRunning(1))) {
            HlsPackage hls = packageOf("film.mkv", engine);
            Files.createDirectory(folder.resolve("package"));
            Files.writeString(folder.resolve("package").resolve("notes.txt"), "keep me");
            Job refused = engine.submit("package", hls);
            Path film = folder.resolve("film.mkv");
            Job withPictures = engine.submit(
                    "subtitles", HlsPackage.of(film, withDvdSubtitles(ffmpeg.probe(film)), folder.resolve("other")));
            Job next = engine.submit("next", quick(file("next.mkv")));

            JobSnapshot end = refused.await();
            assertThat(end.state()).isEqualTo(JobState.FAILED);
            assertThat(end.failure().orElseThrow().message()).contains("isn't empty");
            assertThat(end.failure().orElseThrow().exitCode()).isEmpty();
            assertThat(withPictures.await().failure().orElseThrow().message()).contains("dvd_subtitle");
            assertThat(next.await().state()).isEqualTo(JobState.COMPLETED);
            assertThat(folder.resolve("package").resolve("notes.txt")).hasContent("keep me");
        }
    }

    private HlsPackage packageOf(String film, JobEngine engine) throws InterruptedException {
        engine.submit("film", quick(file(film))).await();
        Path source = folder.resolve(film);
        return HlsPackage.of(source, ffmpeg.probe(source), folder.resolve("package"));
    }

    private static MediaInfo withDvdSubtitles(MediaInfo film) {
        List<MediaStream> streams = new ArrayList<>(film.streams());
        streams.add(new SubtitleStream(2, Optional.of("dvd_subtitle"), Set.of(), Map.of(), Map.of()));
        return new MediaInfo(film.input(), film.formatName(), film.duration(), film.sizeBytes(), film.bitRate(), streams,
                film.chapters(), film.tags(), film.properties(), film.rawJson());
    }

    @Test
    void stopsAJobAndLeavesAPlayableFile() throws InterruptedException {
        CountDownLatch working = new CountDownLatch(3);
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            engine.addListener(job -> job.progress().ifPresent(progress -> working.countDown()));
            Job job = engine.submit("film", slow(file("film.mkv")));
            working.await();
            assertThat(started()).isNotEmpty();

            job.stop();

            assertThat(job.await().state()).isEqualTo(JobState.STOPPED);
            assertThat(started()).isEmpty();
        }
        assertThat(ffmpeg.probe(folder.resolve("film.mkv")).duration().orElseThrow()).isPositive();
    }

    /** A recording with a limit is a success: the file can be played. */
    @Test
    void stopsAJobAfterItsTimeLimit() throws InterruptedException {
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            JobSnapshot end = engine.submit(JobRequest.of("film", slow(file("film.mkv")))
                            .withTimeLimit(Duration.ofSeconds(2)))
                    .await();

            assertThat(end.state()).isEqualTo(JobState.STOPPED);
            assertThat(end.stopReason()).contains(StopReason.TIME_LIMIT);
            assertThat(started()).isEmpty();
        }
        assertThat(ffmpeg.probe(folder.resolve("film.mkv")).duration().orElseThrow()).isPositive();
    }

    /** The first attempt leaves a part of the film, and the second still doesn't need overwrite(). */
    @Test
    void triesAgainAfterAPartialFile() throws InterruptedException, IOException {
        Path target = folder.resolve("result.mkv");
        Path damaged = damagedFilm();
        AtomicInteger attempts = new AtomicInteger();
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            TaskSource source = () ->
                    strict(attempts.incrementAndGet() == 1 ? damaged : folder.resolve("good.mkv"), target);
            JobSnapshot end = engine.submit(JobRequest.of("film", source).withRetries(1, Duration.ZERO)).await();

            assertThat(end.state()).isEqualTo(JobState.COMPLETED);
            assertThat(end.failedAttempts()).isOne();
            assertThat(ffmpeg.probe(target).duration().orElseThrow()).isGreaterThan(Duration.ofSeconds(19));

            JobSnapshot last = engine.submit(JobRequest.of("film", strict(damaged, folder.resolve("other.mkv")))
                            .withRetries(1, Duration.ZERO))
                    .await();
            assertThat(last.failedAttempts()).isEqualTo(2);
            assertThat(folder.resolve("other.mkv")).isNotEmptyFile();
        }
    }

    /** As the documentation shows it. */
    @Test
    void showsTheLogOfEachAttemptAndRunsAJobAfterAnother() throws InterruptedException {
        Path target = folder.resolve("result.mkv");
        FFmpegCommand command = FFmpegCommand.raw("-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=2",
                "-c:v", "mpeg4", target.toString());
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            Job film = engine.submit("Film", command);
            Job pictures = engine.submit(JobRequest.of("Pictures", () ->
                            Recipes.thumbnails(ffmpeg.probe(target), 2, folder.resolve("picture-%d.jpg")))
                    .withDependencies(film));

            assertThat(pictures.await().state()).isEqualTo(JobState.COMPLETED);
            JobAttempt attempt = film.attempts().getFirst();
            assertThat(film.attempts()).hasSize(1);
            assertThat(attempt.failure()).isEmpty();
            assertThat(attempt.log().orElseThrow().toString()).contains("-c:v mpeg4", "Video: mpeg4");
        }
    }

    @Test
    void neverReplacesAFileThatSomebodyMadeDuringThePause() throws InterruptedException, IOException {
        Path target = folder.resolve("result.mkv");
        try (JobEngine engine = JobEngine.create(ffmpeg)) {
            Job job = engine.submit(JobRequest.of("film", strict(damagedFilm(), target))
                    .withRetries(3, Duration.ofSeconds(1)));
            while (job.snapshot().failedAttempts() == 0) {
                Thread.sleep(5);
            }
            Files.writeString(target, "mine");

            JobSnapshot end = job.await();

            assertThat(end.state()).isEqualTo(JobState.FAILED);
            assertThat(end.failedAttempts()).isEqualTo(2);
            assertThat(end.failure().orElseThrow().message()).contains("already exists", "The attempt before");
            assertThat(target).hasContent("mine");
        }
    }

    /** Fails at the first thing that can't be decoded. */
    private static FFmpegCommand strict(Path film, Path target) {
        return FFmpegCommand.raw("-i", film.toString(), "-c:v", "mpeg2video", target.toString()).option("-xerror");
    }

    /** Its second half can't be decoded. The film before that is called good.mkv. */
    private Path damagedFilm() throws InterruptedException, IOException {
        Path good = folder.resolve("good.mkv");
        ffmpeg.run(FFmpegCommand.raw("-f", "lavfi", "-i", "testsrc2=size=128x72:rate=25:duration=20", "-c:v", "mpeg4",
                good.toString()));
        byte[] bytes = Files.readAllBytes(good);
        for (int i = bytes.length / 2; i < bytes.length / 2 + 20_000; i++) {
            bytes[i] = (byte) (i * 37);
        }
        return Files.write(folder.resolve("damaged.mkv"), bytes);
    }

    @Test
    void leavesNothingRunningWhenClosed() throws InterruptedException {
        CountDownLatch working = new CountDownLatch(3);
        JobEngine engine = JobEngine.create(ffmpeg);
        engine.addListener(job -> job.progress().ifPresent(progress -> working.countDown()));
        List<Job> jobs = List.of(
                engine.submit("first", slow(file("first.mkv"))),
                engine.submit("second", slow(file("second.mkv"))),
                engine.submit("third", slow(file("third.mkv"))));
        working.await();
        assertThat(started()).isNotEmpty();

        engine.close();

        assertThat(started()).isEmpty();
        assertThat(jobs).extracting(job -> job.snapshot().state().isFinished()).containsOnly(true);
        assertThat(jobs.getLast().snapshot().state()).isEqualTo(JobState.CANCELLED);
        assertThat(folder.resolve("third.mkv")).doesNotExist();
    }

    /** Once with System.exit, once because main returns. */
    @ParameterizedTest
    @ValueSource(strings = {"", ExitingProgram.RETURN})
    void leavesNothingRunningWhenTheProgramExits(String how) throws IOException, InterruptedException {
        String[] arguments = how.isEmpty() ? new String[0] : new String[] {how};

        List<String> lines = ChildProgram.run(ExitingProgram.class, folder, arguments);

        List<Long> processes = lines.stream()
                .filter(line -> line.startsWith(ExitingProgram.PROCESS))
                .map(line -> Long.valueOf(line.substring(ExitingProgram.PROCESS.length())))
                .toList();
        assertThat(processes).isNotEmpty();
        assertThat(processes).noneMatch(pid -> ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
        assertThat(lines).contains("running STOPPED ENGINE_CLOSED", "second CANCELLED ENGINE_CLOSED",
                "third CANCELLED ENGINE_CLOSED");
    }

    @Test
    void cancelsAJobIfTheProgramExitsWhileItsTaskIsMade() throws IOException, InterruptedException {
        ffmpeg.run(quick(file("film.mkv")));

        List<String> lines = ChildProgram.run(PreparingProgram.class, folder, file("film.mkv"));

        assertThat(lines).contains("CANCELLED ENGINE_CLOSED");
    }

    @Test
    void runsTheExamplesOfTheSpecification() throws IOException, InterruptedException {
        ffmpeg.run(quick(file("holiday.mkv")));

        List<String> lines = ChildProgram.run(UsageExamples.class, folder);

        assertThat(lines)
                .contains("Holiday film: COMPLETED", "1 Copy QUEUED", "1 Copy RUNNING", "1  COMPLETED  Copy",
                        "2  FAILED  Missing", "  Error opening input file missing.mkv.")
                .anyMatch(line -> line.startsWith("Missing failed: "));
        assertThat(ffmpeg.probe(folder.resolve("holiday.mp4")).streams()).hasSize(2);
        assertThat(ffmpeg.probe(folder.resolve("copy.mkv")).streams()).hasSize(2);
    }
}
