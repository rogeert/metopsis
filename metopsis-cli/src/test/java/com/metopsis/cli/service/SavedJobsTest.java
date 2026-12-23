package com.metopsis.cli.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.TestMedia;
import com.metopsis.cli.protocol.Answer;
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
import com.metopsis.engine.EngineSettings;
import com.metopsis.engine.JobEngine;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The list over the end of a service, with one job at a time. */
@Timeout(60)
class SavedJobsTest {

    private static final EngineSettings SETTINGS = new EngineSettings(1, 3);
    private static final Settings SLOW = new Settings.Options(List.of(TestMedia.slowOptions()));
    private static final Settings COPY =
            new Settings.Codecs(Picture.COPY, Quality.NORMAL, PictureSize.ORIGINAL, Sound.COPY);

    /** A service without its socket. */
    private final class Run {

        private final JobEngine engine = JobEngine.create(ffmpeg, SETTINGS);
        private final ServiceJobs jobs;

        Run(Path list) throws Exception {
            jobs = new ServiceJobs(
                    engine, SETTINGS, new InputProbe(ffmpeg), ffmpeg::graphicsCard, new JobListFile(list));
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
        assertThat(second.clear()).isEqualTo(new Answer.Cleared(1));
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
                .containsExactly(JobStatus.INTERRUPTED, JobStatus.WAITING);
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

        String reason = "A file with this name was made or changed meanwhile";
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
        Path inTheWay = Files.createDirectory(folder.resolve("jobs.dat.new"));

        assertThatExceptionOfType(RefusedException.class)
                .isThrownBy(() -> jobs.add(job("refused.mkv", IfTaken.REFUSE, COPY)))
                .satisfies(e -> assertThat(e.answer().reason()).isEqualTo(Refusal.LIST_NOT_SAVED));
        jobs.stop(1);
        awaitEnd(jobs, 1);
        Thread.sleep(300);
        assertThat(jobs.list("").isSaved()).isFalse();
        assertThat(jobs.list("").jobs()).extracting(JobRow::state)
                .containsExactly(JobStatus.STOPPED, JobStatus.WAITING);

        Files.delete(inTheWay);
        assertThat(jobs.add(job("accepted.mkv", IfTaken.REFUSE, COPY)).number()).isEqualTo(3);
        assertThat(awaitEnd(jobs, 2).state()).as("tried again").isEqualTo(JobStatus.COMPLETED);
        assertThat(jobs.list("").isSaved()).isTrue();
    }

    /** The slow way: nobody asks for anything, and the service tries again by itself. */
    @Test
    void triesToSaveAgainByItself() throws Exception {
        ServiceJobs jobs = start(list);
        jobs.add(job("running.mkv", IfTaken.REFUSE, SLOW));
        jobs.add(job("waiting.mkv", IfTaken.REFUSE, COPY));
        Path inTheWay = Files.createDirectory(folder.resolve("jobs.dat.new"));
        jobs.stop(1);
        awaitEnd(jobs, 1);
        Files.delete(inTheWay);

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

        assertThat(second.list("").jobs()).extracting(JobRow::number).containsExactly(2L, 3L, 4L);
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
}
