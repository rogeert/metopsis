package com.metopsis.cli.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.TestMedia;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import com.metopsis.cli.protocol.Writer;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegFailedException;
import com.metopsis.core.VideoCodec;
import com.metopsis.core.VideoEncoder;
import com.metopsis.engine.EngineSettings;
import com.metopsis.engine.JobEngine;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.TestAbortedException;

/** The list over the end of a service, with one job at a time. */
@Timeout(60)
class SavedJobsTest {

    private static final EngineSettings SETTINGS = EngineSettings.defaults().withMaxRunning(1).withKeptFinished(3);
    private static final Settings SLOW = new Settings.Options(List.of(TestMedia.slowOptions()));
    private static final Settings COPY =
            new Settings.Codecs(Picture.COPY, Quality.NORMAL, PictureSize.ORIGINAL, Sound.COPY);

    /** A service without its socket. */
    private final class Run {

        private final JobEngine engine = JobEngine.create(ffmpeg, SETTINGS);
        private final ServiceJobs jobs;

        Run(Path list) throws Exception {
            this(list, ffmpeg::graphicsCard);
        }

        Run(Path list, JobTasks.GraphicsCard card) throws Exception {
            jobs = new ServiceJobs(engine, SETTINGS, new JobTasks(new InputProbe(ffmpeg), card),
                    new JobListFile(list));
            jobs.load();
            jobs.begin();
        }

        /** Ends everything without a wish of the user, like a system that shuts down. */
        void end() throws InterruptedException {
            jobs.end();
            engine.close();
            jobs.saveLast();
        }
    }

    @TempDir
    private Path folder;

    private FFmpeg ffmpeg;
    private Path film;
    private Path list;
    private final List<Run> runs = new ArrayList<>();

    @BeforeEach
    void prepare() throws InterruptedException {
        ffmpeg = InstalledFFmpeg.orSkip();
        film = TestMedia.film(ffmpeg, folder.resolve("film.mkv"), "320x180", 10);
        list = folder.resolve("jobs.dat");
    }

    @AfterEach
    void end() throws InterruptedException {
        for (Run run : runs) {
            run.end();
        }
    }

    private ServiceJobs start(Path from) throws Exception {
        Run run = new Run(from);
        runs.add(run);
        return run.jobs;
    }

    /** What a crash at this moment would leave. */
    private Path copyOfList(String name) throws Exception {
        return Files.copy(list, folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
    }

    @Test
    void finishedJobsComeBackAndNumbersGoOn() throws Exception {
        ServiceJobs first = start(list);
        awaitEnd(first, first.add(job("a.mp4", IfTaken.REFUSE, COPY)).number());
        Answer.JobDetails before = first.details(1);
        runs.removeLast().end();

        ServiceJobs second = start(list);

        assertThat(second.details(1).row()).usingRecursiveComparison()
                .ignoringFields("speed", "startedAt", "finishedAt").isEqualTo(before.row());
        assertThat(second.details(1).settings()).isEqualTo(COPY);
        assertThat(second.list("").interrupted()).isZero();
        assertThat(second.clear()).isEqualTo(new Answer.Cleared(1, 0, true));
        runs.removeLast().end();
        ServiceJobs third = start(list);
        assertThat(third.list("").jobs()).isEmpty();
        assertThat(third.add(job("b.mp4", IfTaken.REFUSE, COPY)).number()).isEqualTo(2);
        assertThat(folder.resolve("a.mp4")).exists();
    }

    @Test
    void afterACrashWaitingJobsGoOnAndRunningOnesDont() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(job("waiting.mkv", IfTaken.REFUSE, COPY));
        first.add(job("cancelled.mkv", IfTaken.REFUSE, COPY));
        first.stop(3);
        // FFmpeg is started in the background, and then its process is saved.
        while (!(new JobListFile(copyOfList("check.dat")).load().list().jobs().getFirst().writer()
                instanceof SavedList.Writer.Process)) {
            Thread.sleep(10);
        }
        Path left = copyOfList("left.dat");

        // The first engine still runs its FFmpeg, as if it had outlived the service.
        ServiceJobs second = start(left);

        assertThat(second.list("").interrupted()).isEqualTo(1);
        assertThat(second.details(1).row().state()).isEqualTo(JobStatus.INTERRUPTED);
        assertThat(second.details(1).writer()).isInstanceOf(Writer.Process.class);
        assertThat(second.list("").unfinishedFiles()).contains(folder.resolve("running.mkv").toString());
        assertThat(awaitEnd(second, 2).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(second.details(3).row().state()).isEqualTo(JobStatus.CANCELLED);
        assertThat(folder.resolve("cancelled.mkv")).doesNotExist();

        // Its file is protected, and it stays in the list, until that FFmpeg has ended.
        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> second.add(job("running.mkv", IfTaken.REPLACE, COPY)))
                .satisfies(e -> assertThat(e.answer().reason()).isEqualTo(Refusal.OUTPUT_IN_USE));
        assertThat(second.clear().jobs()).isEqualTo(2);
        assertThat(first.details(1).row().state()).as("nobody has ended it").isEqualTo(JobStatus.RUNNING);
        first.stop(1);
        awaitEnd(first, 1);
        assertThat(second.details(1).writer()).isEqualTo(new Writer.Nobody());
        assertThat(second.clear().jobs()).isEqualTo(1);
    }

    @Test
    void anEndThatTheUserDidntWantKeepsTheQueue() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(job("waiting.mkv", IfTaken.REFUSE, COPY));
        runs.removeLast().end();

        SavedList saved = new JobListFile(list).load().list();

        assertThat(saved.jobs()).extracting(SavedList.Job::status)
                .containsExactly(JobStatus.RUNNING, JobStatus.WAITING);
        assertThat(saved.jobs().getFirst().writer()).isEqualTo(new SavedList.Writer.Nobody());
        ServiceJobs second = start(list);
        assertThat(second.list("").interrupted()).isEqualTo(1);
        assertThat(second.details(1).row().state()).isEqualTo(JobStatus.INTERRUPTED);
        assertThat(second.details(1).writer()).isEqualTo(new Writer.Nobody());
        awaitEnd(second, 2);
        runs.removeLast().end();
        assertThat(start(list).list("").interrupted()).as("reported only once").isZero();
    }

    @Test
    void anEndThatTheUserWantedEndsTheQueue() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(job("waiting.mkv", IfTaken.REFUSE, COPY));
        first.beginClosing(true);
        assertThat(new JobListFile(copyOfList("left.dat")).load().list().jobs().get(1).status())
                .as("saved before the answer").isEqualTo(JobStatus.CANCELLED);
        runs.removeLast().end();

        assertThat(new JobListFile(list).load().list().jobs()).extracting(SavedList.Job::status)
                .satisfiesExactly(
                        running -> assertThat(running).isIn(JobStatus.STOPPED, JobStatus.ABORTED),
                        waiting -> assertThat(waiting).isEqualTo(JobStatus.CANCELLED));
    }

    @Test
    void neverTouchesAFileThatWasMadeOrChangedMeanwhile() throws Exception {
        Path replaced = Files.writeString(folder.resolve("replaced.mkv"), "old");
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(job("new.mkv", IfTaken.REPLACE, COPY));
        first.add(job("replaced.mkv", IfTaken.REPLACE, COPY));
        Path unchanged = Files.writeString(folder.resolve("unchanged.mkv"), "old");
        first.add(job("unchanged.mkv", IfTaken.REPLACE, COPY));
        Path made = Files.writeString(folder.resolve("new.mkv"), "mine");
        Files.writeString(replaced, "mine too");
        first.stop(1);

        String reason = "A file with this name was made, changed or deleted meanwhile";
        assertThat(awaitEnd(first, 2).reason()).contains(reason);
        assertThat(awaitEnd(first, 3).reason()).contains(reason);
        assertThat(awaitEnd(first, 4).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(made).hasContent("mine");
        assertThat(replaced).hasContent("mine too");
        assertThat(Files.size(unchanged)).isGreaterThan(1000);
    }

    @Test
    void startsNothingThatCantBeSaved() throws Exception {
        ServiceJobs jobs = start(list);
        jobs.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        jobs.add(job("waiting.mkv", IfTaken.REFUSE, COPY));
        blockSaving();

        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> jobs.add(job("refused.mkv", IfTaken.REFUSE, COPY)))
                .satisfies(e -> assertThat(e.answer().reason()).isEqualTo(Refusal.LIST_NOT_SAVED));
        jobs.stop(1);
        awaitEnd(jobs, 1);
        Thread.sleep(300);
        assertThat(jobs.list("").isSaved()).isFalse();
        // FFmpeg 6.1 ends with an error if it is stopped before it has written anything.
        assertThat(jobs.details(1).row().state()).isIn(JobStatus.STOPPED, JobStatus.ABORTED);
        assertThat(jobs.details(2).row().state()).isEqualTo(JobStatus.WAITING);

        allowSaving();
        assertThat(jobs.add(job("accepted.mkv", IfTaken.REFUSE, COPY)).number()).isEqualTo(3);
        assertThat(awaitEnd(jobs, 2).state()).as("tried again").isEqualTo(JobStatus.COMPLETED);
        assertThat(jobs.list("").isSaved()).isTrue();
    }

    @Test
    void neverTouchesAFileThatWasMadeWhileTheServiceWasOff() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(job("off.mkv", IfTaken.REPLACE, COPY));
        runs.removeLast().end();
        Path made = Files.writeString(folder.resolve("off.mkv"), "mine");

        JobRow failed = awaitEnd(start(list), 2);

        assertThat(failed.reason()).contains("A file with this name was made, changed or deleted meanwhile");
        assertThat(made).hasContent("mine");
    }

    @Test
    void neverTouchesASeriesThatChangedMeanwhile() throws Exception {
        Settings pictures = new Settings.Options(List.of("-r", "1"));
        for (String name : List.of("gone", "changed", "same")) {
            Files.writeString(folder.resolve(name + "-1.png"), "old");
            Files.writeString(folder.resolve(name + "-2.png"), "old");
        }
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        for (String name : List.of("made", "gone", "changed", "same")) {
            first.add(job(name + "-%d.png", IfTaken.REPLACE, pictures));
        }
        runs.removeLast().end();
        Path made = Files.writeString(folder.resolve("made-7.png"), "mine");
        Files.delete(folder.resolve("gone-2.png"));
        Path changed = Files.writeString(folder.resolve("changed-2.png"), "mine too");

        ServiceJobs second = start(list);

        String reason = "A file with this name was made, changed or deleted meanwhile";
        for (int number = 2; number <= 4; number++) {
            assertThat(awaitEnd(second, number).reason()).contains(reason);
        }
        assertThat(awaitEnd(second, 5).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(made).hasContent("mine");
        assertThat(folder.resolve("made-1.png")).doesNotExist();
        assertThat(folder.resolve("gone-1.png")).hasContent("old");
        assertThat(changed).hasContent("mine too");
        assertThat(Files.size(folder.resolve("same-1.png"))).isGreaterThan(100);
    }

    /** Asking the card can take a while, so the file is looked at after that. Needs a card, or it would fail anyway. */
    @Test
    void neverTouchesAFileThatWasMadeWhileTheCardWasAsked() throws Exception {
        VideoEncoder encoder = encoderOnCardOrSkip();
        Path replaced = Files.writeString(folder.resolve("asked.mkv"), "old");
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(job("asked.mkv", IfTaken.REPLACE, new Settings.Codecs(
                Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC, EncodeOn.GRAPHICS_CARD)));
        runs.removeLast().end();

        Run second = new Run(list, _ -> {
            try {
                Files.writeString(replaced, "mine now");
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return encoder;
        });
        runs.add(second);

        assertThat(awaitEnd(second.jobs, 2).state()).isEqualTo(JobStatus.FAILED);
        assertThat(replaced).hasContent("mine now");
    }

    private VideoEncoder encoderOnCardOrSkip() throws InterruptedException {
        try {
            return ffmpeg.graphicsCard(VideoCodec.H264);
        } catch (FFmpegFailedException e) {
            throw new TestAbortedException("There is no graphics card that can encode.", e);
        }
    }

    /** The process of this test stands for an FFmpeg that outlived its service. */
    @Test
    void recognisesAProcessByItsIdAndItsStart() throws Exception {
        ProcessHandle self = ProcessHandle.current();
        Instant start = self.info().startInstant().orElseThrow();
        List<SavedList.Writer> writers = List.of(
                new SavedList.Writer.Process(self.pid(), start),
                new SavedList.Writer.Process(self.pid(), start.minus(Duration.ofHours(1))),
                new SavedList.Writer.Unknown(),
                new SavedList.Writer.Nobody());
        List<SavedList.Job> jobs = new ArrayList<>();
        for (SavedList.Writer writer : writers) {
            long number = jobs.size() + 1;
            // The service saves real paths, and a temporary folder can be behind a link or a short name.
            String output = folder.toRealPath().resolve(number + ".mkv").toString();
            jobs.add(new SavedList.Job(
                    number, List.of(film.toString()), output, false, SavedList.Making.of(COPY), Optional.empty(),
                    List.of(), List.of(output), Optional.empty(), JobStatus.RUNNING, Optional.of(start),
                    Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(), writer));
        }
        new JobListFile(list).save(new SavedList(4, jobs));

        // Twice, because the second service only knows what the first one saved.
        for (int run = 1; run <= 2; run++) {
            ServiceJobs loaded = start(list);
            List<Writer> found = new ArrayList<>();
            for (int number = 1; number <= 4; number++) {
                found.add(loaded.details(number).writer());
            }
            assertThat(found).containsExactly(
                    new Writer.Process(self.pid()), new Writer.Nobody(), new Writer.Unknown(), new Writer.Nobody());
            for (int number : List.of(1, 3)) {
                assertThatExceptionOfType(RefusedException.class)
                        .isThrownBy(() -> loaded.add(job(number + ".mkv", IfTaken.REPLACE, COPY)))
                        .satisfies(e -> assertThat(e.answer().reason()).isEqualTo(Refusal.OUTPUT_IN_USE));
            }
            if (run == 1) {
                runs.removeLast().end();
            }
        }
        ServiceJobs last = runs.getLast().jobs;
        // More than are kept: those that may still be written don't make room.
        for (int number = 5; number <= 8; number++) {
            awaitEnd(last, last.add(job(number + ".mkv", IfTaken.REFUSE, COPY)).number());
        }
        awaitNumbers(last, 1, 3, 6, 7, 8);
        assertThat(last.clear()).isEqualTo(new Answer.Cleared(4, 1, true));
    }

    @Test
    void aJobWithoutAUsableNameEnds() throws Exception {
        ServiceJobs jobs = start(list);
        Answer.Added added = jobs.add(new NewJob(
                "https://me@", folder.resolve("a.mkv").toString(), IfTaken.REFUSE, COPY, Optional.empty()));

        assertThat(awaitEnd(jobs, added.number()).state()).isEqualTo(JobStatus.FAILED);
        assertThat(jobs.details(added.number()).row().name()).isEqualTo("Job 1");
    }

    @Test
    void saysIfACancelledOrClearedJobMayComeBack() throws Exception {
        ServiceJobs jobs = start(list);
        jobs.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        jobs.add(job("waiting.mkv", IfTaken.REFUSE, COPY));
        blockSaving();

        assertThat(jobs.stop(2)).isEqualTo(new Answer.JobsStopping(0, 1, false));
        assertThat(jobs.clear()).isEqualTo(new Answer.Cleared(1, 0, false));
        allowSaving();
        assertThat(jobs.clear()).isEqualTo(new Answer.Cleared(0, 0, true));
    }

    @Test
    void doesntStartWithAPathThatTheSystemCantUse() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("a.mkv", IfTaken.REFUSE, SLOW));
        runs.removeLast().end();
        SavedList.Job good = new JobListFile(list).load().list().jobs().getFirst();
        new JobListFile(list).save(new SavedList(1, List.of(new SavedList.Job(
                1, good.inputs(), "\0", false, good.settings(), good.length(), good.inputFiles(), good.outputFiles(),
                good.before(), good.status(), good.startedAt(), good.finishedAt(), good.time(), good.sizeBytes(),
                good.reason(), good.errors(), good.writer()))));
        byte[] bytes = Files.readAllBytes(list);

        assertThatExceptionOfType(IOException.class).isThrownBy(() -> new Run(list));
        assertThat(list).hasBinaryContent(bytes);
    }

    /** The slow way: nobody asks for anything, and the service tries again by itself. */
    @Test
    void triesToSaveAgainByItself() throws Exception {
        ServiceJobs jobs = start(list);
        jobs.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        jobs.add(job("waiting.mkv", IfTaken.REFUSE, COPY));
        blockSaving();
        jobs.stop(1);
        awaitEnd(jobs, 1);
        allowSaving();

        assertThat(awaitEnd(jobs, 2).state()).isEqualTo(JobStatus.COMPLETED);
    }

    @Test
    void aWaitingJobThatCantBeMadeAgainFails() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        Path other = Files.copy(film, folder.resolve("other.mkv"));
        first.add(new NewJob(
                other.toString(), folder.resolve("stream").toString(), IfTaken.REFUSE, new Settings.Streaming(),
                Optional.empty()));
        runs.removeLast().end();
        Files.delete(other);

        JobRow failed = awaitEnd(start(list), 2);

        assertThat(failed.state()).isEqualTo(JobStatus.FAILED);
        assertThat(failed.reason().orElseThrow()).startsWith("FFmpeg can't read the input: ");
        assertThat(folder.resolve("stream")).doesNotExist();
    }

    @Test
    void recipesGoOnAfterARestart() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(new NewJob(
                List.of(film.toString(), film.toString()), folder.resolve("all.mp4").toString(), IfTaken.REFUSE,
                new Settings.Join(EncodeOn.PROCESSOR), Optional.of(Duration.ofSeconds(20))));
        first.add(job("p.jpg", IfTaken.REFUSE, new Settings.Pictures(2, Optional.of(100L))));
        List<Answer.JobDetails> before = List.of(first.details(2), first.details(3));
        runs.removeLast().end();

        ServiceJobs second = start(list);

        for (Answer.JobDetails old : before) {
            assertThat(awaitEnd(second, old.row().number()).state()).isEqualTo(JobStatus.COMPLETED);
            Answer.JobDetails now = second.details(old.row().number());
            assertThat(now.inputs()).isEqualTo(old.inputs());
            assertThat(now.outputs()).isEqualTo(old.outputs());
            assertThat(now.settings()).isEqualTo(old.settings());
            assertThat(old.outputs()).allSatisfy(output -> assertThat(Path.of(output)).isNotEmptyFile());
        }
    }

    @Test
    void aStreamingJobGoesOnAfterARestart() throws Exception {
        ServiceJobs first = start(list);
        first.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        first.add(job("stream", IfTaken.REFUSE, new Settings.Streaming()));
        runs.removeLast().end();

        assertThat(awaitEnd(start(list), 2).state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(folder.resolve("stream/master.m3u8")).exists();
    }

    @Test
    void keepsOnlySoManyFinishedJobsOverARestart() throws Exception {
        ServiceJobs first = start(list);
        for (int i = 1; i <= 3; i++) {
            awaitEnd(first, first.add(job(i + ".mkv", IfTaken.REFUSE, COPY)).number());
        }
        runs.removeLast().end();

        ServiceJobs second = start(list);
        awaitEnd(second, second.add(job("4.mkv", IfTaken.REFUSE, COPY)).number());

        awaitNumbers(second, 2, 3, 4);
    }

    /**
     * A folder in the way of the new file is like a full disk: the list can't be written. The service may be writing
     * that file just now, for the start of a job.
     */
    private void blockSaving() throws Exception {
        Path inTheWay = folder.resolve("jobs.dat.new/full");
        while (!Files.isDirectory(inTheWay)) {
            try {
                Files.createDirectories(inTheWay);
            } catch (FileSystemException e) {
                Thread.sleep(1);
            }
        }
    }

    /** The service tries to save again by itself, and then tries to remove the folder too: Windows allows only one. */
    private void allowSaving() throws Exception {
        Path inTheWay = folder.resolve("jobs.dat.new");
        Files.delete(inTheWay.resolve("full"));
        while (Files.isDirectory(inTheWay)) {
            try {
                Files.deleteIfExists(inTheWay);
            } catch (FileSystemException e) {
                // Still held open, or the service has just put its file there.
                Thread.sleep(10);
            }
        }
    }

    private NewJob job(String output, IfTaken ifTaken, Settings settings) {
        return new NewJob(
                film.toString(), folder.resolve(output).toString(), ifTaken, settings,
                Optional.of(Duration.ofSeconds(10)));
    }

    /** Until it has ended and that is saved. */
    private static JobRow awaitEnd(ServiceJobs jobs, long number) throws Exception {
        while (!jobs.details(number).row().state().isFinished()) {
            Thread.sleep(20);
        }
        return jobs.details(number).row();
    }

    /** A job shows its end a moment before the oldest ones go. */
    private static void awaitNumbers(ServiceJobs jobs, long... numbers) throws Exception {
        List<Long> expected = LongStream.of(numbers).boxed().toList();
        while (!jobs.list("").jobs().stream().map(JobRow::number).toList().equals(expected)) {
            Thread.sleep(20);
        }
    }
}
