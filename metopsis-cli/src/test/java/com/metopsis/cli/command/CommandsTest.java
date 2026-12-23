package com.metopsis.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.FakeService;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartOptions;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
import com.metopsis.engine.JobState;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

class CommandsTest {

    private static final Instant TIME = Instant.parse("2026-05-04T12:00:00Z");

    private final FakeService service = new FakeService(TIME);
    private final List<StartOptions> startOptions = new ArrayList<>();
    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();

    private int run(String... arguments) {
        CommandLine program = MetopsisCommand.create(new Home(Path.of("unused")), options -> {
            startOptions.add(options);
            return service;
        });
        return program.setOut(new PrintWriter(out)).setErr(new PrintWriter(err)).execute(arguments);
    }

    private NewJob added() {
        return service.requests(Request.Submit.class).getLast().job();
    }

    private void addJob(JobState state) {
        boolean hasStarted = state != JobState.QUEUED;
        service.jobs.add(new JobRow(
                service.jobs.size() + 1, "holiday.mkv", state, Optional.of(Duration.ofMinutes(10)),
                Optional.of(Duration.ofMinutes(6)).filter(_ -> hasStarted), Optional.of(2.0), Optional.empty(),
                Optional.of(TIME).filter(_ -> hasStarted), Optional.of(TIME).filter(_ -> state.isFinished()),
                Optional.of("The disk is full").filter(_ -> state == JobState.FAILED)));
    }

    @Test
    void startsAJobWithFullPaths() {
        assertThat(run("start", "holiday.mkv", "holiday.mp4")).isZero();

        assertThat(out).hasToString("Job 1 is waiting: holiday.mkv" + System.lineSeparator());
        assertThat(added()).isEqualTo(new NewJob(
                Path.of("holiday.mkv").toAbsolutePath().toString(), Path.of("holiday.mp4").toAbsolutePath().toString(),
                IfTaken.REFUSE,
                new Settings.Codecs(Picture.H264, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC),
                service.media.length()));
    }

    @Test
    void takesChoicesInSmallLetters() {
        run("start", "https://example.com/a.m3u8", "b.mkv", "--video", "h265", "--quality", "small", "--audio", "opus",
                "--replace");

        assertThat(added().input()).isEqualTo("https://example.com/a.m3u8");
        assertThat(added().ifTaken()).isEqualTo(IfTaken.REPLACE);
        assertThat(added().settings())
                .isEqualTo(new Settings.Codecs(Picture.H265, Quality.SMALL, PictureSize.ORIGINAL, Sound.OPUS));
    }

    @Test
    void takesFFmpegOptionsAfterTwoDashes() {
        run("start", "a.mkv", "b.mp4", "--", "-vf", "scale=1280:-2", "-c:a", "copy");
        assertThat(added().settings())
                .isEqualTo(new Settings.Options(List.of("-vf", "scale=1280:-2", "-c:a", "copy")));
        assertThat(added().length()).isEqualTo(service.media.length());

        run("start", "a.mkv", "b.mp4", "--", "-t", "10");
        assertThat(added().length()).as("-t changes it").isEmpty();
    }

    @Test
    void makesAFolderForStreaming() {
        service.media = new MediaSummary(
                service.media.length(), service.media.picture(), 1, 2, service.media.sizeBytes());

        assertThat(run("start", "a.mkv", "a-stream", "--hls", "--replace")).isZero();

        assertThat(added().settings()).isEqualTo(new Settings.Streaming());
        assertThat(added().ifTaken()).isEqualTo(IfTaken.REPLACE);
        assertThat(added().length()).isEqualTo(service.media.length());
        assertThat(out.toString()).contains("Subtitle tracks left out", "format: 2");
    }

    @Test
    void encodesOnTheGraphicsCard() {
        run("start", "a.mkv", "b.mp4", "--graphics-card", "--video", "h265");
        assertThat(added().settings()).isEqualTo(new Settings.Codecs(
                Picture.H265, Quality.NORMAL, PictureSize.ORIGINAL, Sound.AAC, EncodeOn.GRAPHICS_CARD));

        run("start", "a.mkv", "b", "--graphics-card", "--hls");
        assertThat(added().settings()).isEqualTo(new Settings.Streaming(EncodeOn.GRAPHICS_CARD));
    }

    @ParameterizedTest
    @CsvSource({
        "NO_GRAPHICS_CARD, No NVIDIA graphics card", "GRAPHICS_CARD_BUSY, is busy", "NO_CARD_IN_FFMPEG, This FFmpeg"
    })
    void saysHowToDoWithoutAGraphicsCard(Refusal refusal, String reason) {
        service.refuseSubmit = Optional.of(refusal);

        assertThat(run("start", "a.mkv", "b.mp4", "--graphics-card")).isEqualTo(1);
        assertThat(err.toString())
                .contains(reason, "se the processor. For that, leave out --graphics-card.", "FFmpeg said: ");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "start a.mkv b.mp4 --graphics-card --video copy", "start a.mkv b.mp4 --graphics-card --video none",
        "start a.mkv b.mp4 --graphics-card -- -an",
        "start a.mkv b --hls --video h264", "start a.mkv b --hls -- -an", "start a.mkv b --hls --audio none",
        "start a.mkv", "start a.mkv b.mp4 c.mp4", "start a.mkv b.mp4 --video vp9",
        "start a b --video none --audio none",
        "start a.mkv b.mp4 --video copy -- -an", "start a.mkv b.mp4 c.mp4 -- -c copy", "start -- a.mkv b.mp4",
        "start a.mkv -- b.mp4", "start a.mkv b.mp4 c.mp4 -- -an --",
        "stop", "stop 1 --all", "stop one", "status one", "service",
        "service start --jobs 0", "unknown", "--unknown"
    })
    void wrongUsageHasItsOwnExitCode(String arguments) {
        assertThat(run(arguments.split(" "))).isEqualTo(2);
        assertThat(err.toString()).isNotBlank();
        assertThat(service.requests).isEmpty();
    }

    @Test
    void withoutATerminalItOnlyShowsTheHelp() {
        assertThat(run()).isEqualTo(2);
        assertThat(err.toString()).contains("Usage: metopsis", "start", "service");
    }

    @Test
    void saysHowToReplaceAFile() {
        service.refuseSubmit = Optional.of(Refusal.OUTPUT_EXISTS);
        assertThat(run("start", "a.mkv", "holiday.mp4")).isEqualTo(1);
        assertThat(err.toString()).contains("holiday.mp4 exists already.", "--replace");
    }

    @ParameterizedTest
    @CsvSource({"COMPLETED, 0", "FAILED, 1", "STOPPED, 1", "CANCELLED, 1", "ABORTED, 1"})
    void waitsForTheEnd(JobState end, int exitCode) {
        service.numberOfNext = 1;
        addJob(end);

        assertThat(run("start", "a.mkv", "b.mp4", "--wait")).isEqualTo(exitCode);

        assertThat(end == JobState.COMPLETED ? out.toString() : err.toString())
                .contains("Job 1 " + end.name().toLowerCase(Locale.ROOT) + ": ");
    }

    @Test
    void listsJobs() {
        addJob(JobState.COMPLETED);
        addJob(JobState.RUNNING);
        addJob(JobState.QUEUED);

        assertThat(run("list")).isZero();

        assertThat(out.toString().lines()).containsExactly(
                " 1  completed      -  holiday.mkv",
                " 2  running     60 %  holiday.mkv",
                " 3  waiting        -  holiday.mkv");
    }

    @Test
    void showsOneJobAndTheService() {
        addJob(JobState.RUNNING);

        assertThat(run("status", "1")).isZero();
        assertThat(run("status")).isZero();

        assertThat(out.toString()).contains(
                "Job 1: holiday.mkv", "State:    running since ", "Progress: 60 %, about 2 min left",
                "Output:   /films/holiday.mp4", "The service is running (version 1, process 4711).",
                "1 job is running, 1 is waiting, 1 has finished.");
    }

    @Test
    void stops() {
        assertThat(run("stop", "7")).isZero();
        assertThat(run("stop", "--all")).isZero();

        assertThat(service.requests(Request.StopJob.class)).containsExactly(new Request.StopJob(FakeService.RUN, 7));
        assertThat(out.toString().lines())
                .containsExactly("Job 7 is stopping.", "1 job is stopping, 1 was cancelled.");
    }

    @Test
    void stopsTheServiceOnlyWithItsJobsIfAsked() {
        service.refusal = Optional.of(Refusal.JOBS_UNFINISHED);
        assertThat(run("service", "stop")).isEqualTo(1);
        assertThat(err.toString()).contains("--stop-jobs");

        assertThat(run("service", "stop", "--stop-jobs")).isZero();
        assertThat(out.toString()).contains("1 job was stopped. The service has ended.");
    }

    @Test
    void startsTheServiceWithOptions() {
        service.startResult = StartResult.STARTED;
        assertThat(run("service", "start", "--jobs", "2", "--ffmpeg", "tools")).isZero();
        assertThat(startOptions).contains(
                new StartOptions(Optional.of(Path.of("tools").toAbsolutePath()), OptionalInt.of(2)));

        service.startResult = StartResult.WAS_RUNNING;
        assertThat(run("service", "start", "--jobs", "2")).isZero();
        assertThat(run("service", "start", "--jobs", "3")).isEqualTo(1);
        assertThat(err.toString()).contains("no effect");
    }

    @ParameterizedTest
    @CsvSource({"NOT_RUNNING, 3", "NO_FFMPEG, 4", "OTHER_VERSION, 5", "NO_ANSWER, 1", "TOO_MANY_RIGHTS, 1"})
    void everyProblemHasItsExitCode(Problem problem, int exitCode) {
        service.problem = Optional.of(new ServiceException(problem, "what happened"));

        assertThat(run("list")).isEqualTo(exitCode);

        assertThat(err.toString().strip()).isEqualTo("what happened");
        assertThat(out.toString()).isEmpty();
    }

    @Test
    void reportsACrash() {
        service.startResult = StartResult.STARTED_AFTER_CRASH;
        assertThat(run("start", "a.mkv", "b.mp4")).isZero();
        assertThat(err.toString()).contains("ended unexpectedly");
    }

    @Test
    void startingFindsAServiceOfAnotherVersion() {
        service.problem = Optional.of(new ServiceException(Problem.OTHER_VERSION, "another"));

        assertThat(run("service", "start")).isEqualTo(5);
        assertThat(err.toString()).contains("another", "metopsis service stop");
    }

    @Test
    void stoppingWaitsForTheProcess() {
        service.checksUntilGone = 2;

        assertThat(run("service", "stop", "--stop-jobs")).isZero();
        assertThat(service.checksUntilGone).isNegative();
    }

    @ParameterizedTest
    @CsvSource({"NO_ANSWER", "TOO_SLOW"})
    void waitingSurvivesALateAnswer(Problem problem) {
        addJob(JobState.COMPLETED);
        service.numberOfNext = 1;
        service.lateDetails = Optional.of(new ServiceException(problem, "late"));

        assertThat(run("start", "a.mkv", "b.mp4", "--wait")).isZero();
        assertThat(service.requests(Request.Details.class)).hasSize(2);
    }
}
