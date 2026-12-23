package com.metopsis.cli.command;

import com.metopsis.cli.protocol.Answer;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.FakeService;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartOptions;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.Picture;
import com.metopsis.cli.protocol.PictureSize;
import com.metopsis.cli.protocol.Quality;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Sound;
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

    private void addJob(JobStatus state) {
        boolean hasStarted = state != JobStatus.WAITING;
        service.jobs.add(new JobRow(
                service.jobs.size() + 1, "holiday.mkv", state, Optional.of(Duration.ofMinutes(10)),
                Optional.of(Duration.ofMinutes(6)).filter(_ -> hasStarted), Optional.of(2.0), Optional.empty(),
                Optional.of(TIME).filter(_ -> hasStarted), Optional.of(TIME).filter(_ -> state.isFinished()),
                Optional.of("The disk is full").filter(_ -> state == JobStatus.FAILED)));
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

        assertThat(added().inputs()).containsExactly("https://example.com/a.m3u8");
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
                service.media.length(), service.media.picture(), 1, 3, 2, service.media.sizeBytes(),
                Optional.empty());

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
        "NO_GRAPHICS_CARD, No NVIDIA card", "GRAPHICS_CARD_BUSY, is busy", "NO_CARD_IN_FFMPEG, This FFmpeg"
    })
    void saysHowToDoWithoutAGraphicsCard(Refusal refusal, String reason) {
        service.refuseSubmit = Optional.of(refusal);

        assertThat(run("start", "a.mkv", "b.mp4", "--graphics-card")).isEqualTo(1);
        assertThat(err.toString())
                .contains(reason, "Leave out --graphics-card to use the processor.", "FFmpeg said: ");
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
        "audio a.mkv", "audio a.mkv b.mp3 c.mp3", "thumbnail a.mkv", "thumbnail a.mkv b.jpg --at 1 --count 2",
        "thumbnail a.mkv b.jpg --at 1,5", "thumbnail a.mkv b.jpg --count 0", "thumbnail a.mkv b.jpg --width 0",
        "trim a.mkv b.mkv", "trim a.mkv b.mkv --to 5 --length 5", "trim a.mkv b.mkv --from 5 --to 5",
        "trim a.mkv b.mkv --from 5 --to 4", "trim a.mkv b.mkv --length 0", "trim a.mkv b.mkv --to 5s",
        "trim a.mkv b.mkv --to 5 --fast --graphics-card", "join a.mkv b.mkv", "join a.mkv --output b.mkv",
        "join a.mkv b.mkv c.mkv --output",
        "stop", "stop 1 --all", "stop one", "status one", "service",
        "service start --jobs 0", "unknown", "--unknown"
    })
    void wrongUsageHasItsOwnExitCode(String arguments) {
        assertThat(run(arguments.split(" "))).isEqualTo(2);
        assertThat(err.toString()).isNotBlank();
        assertThat(service.requests).isEmpty();
    }

    @Test
    void saysHowToWriteATime() {
        run("trim", "a.mkv", "b.mkv", "--from", "1,5");
        assertThat(err.toString()).contains("'--from'",
                "This isn't a time: 1,5. Write 1:30, or 90 for seconds.");
        run("trim", "a.mkv", "b.mkv");
        assertThat(err.toString()).contains("Say which part: --from, --to or --length.");
    }

    private Settings settingsOf(String command) {
        assertThat(run(command.split(" "))).as("%s", err).isZero();
        assertThat(added().ifTaken()).isEqualTo(IfTaken.REFUSE);
        return added().settings();
    }

    @Test
    void takesTheSoundOut() {
        assertThat(settingsOf("audio a.mkv b.mp3")).isEqualTo(new Settings.Audio());
        assertThat(added().length()).isEqualTo(service.media.length());
        run("audio", "a.mkv", "b.mp3", "--replace");
        assertThat(added().ifTaken()).isEqualTo(IfTaken.REPLACE);
    }

    @Test
    void makesPictures() {
        assertThat(settingsOf("thumbnail a.mkv b.jpg"))
                .isEqualTo(new Settings.OnePicture(Optional.empty(), Optional.empty()));
        assertThat(settingsOf("thumbnail a.mkv b.jpg --at 1:30 --width 640"))
                .isEqualTo(new Settings.OnePicture(Optional.of(Duration.ofSeconds(90)), Optional.of(640L)));
        assertThat(settingsOf("thumbnail a.mkv b.jpg --count 12 --width 320"))
                .isEqualTo(new Settings.Pictures(12, Optional.of(320L)));
        assertThat(settingsOf("thumbnail a.mkv b.jpg --count 1"))
                .isEqualTo(new Settings.OnePicture(Optional.empty(), Optional.empty()));
        assertThat(added().length()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
        "--from 1:00,                     60,    , EXACT, PROCESSOR",
        "--to 1:00 --graphics-card,        0,  60, EXACT, GRAPHICS_CARD",
        "--from 0:30 --length 90 --fast,  30, 120, FAST,  PROCESSOR",
        "--from 0:30 --to 90,             30,  90, EXACT, PROCESSOR"
    })
    void cutsOutAPart(String options, int from, Integer to, Cut cut, EncodeOn encodeOn) {
        assertThat(settingsOf("trim a.mkv b.mkv " + options)).isEqualTo(new Settings.Trim(
                Duration.ofSeconds(from), Optional.ofNullable(to).map(Duration::ofSeconds), cut, encodeOn));
        assertThat(added().length()).isEqualTo(service.media.length()
                .map(all -> to == null ? all : Duration.ofSeconds(to)).map(end -> end.minusSeconds(from)));
        assertThat(out.toString()).doesNotContain("Subtitles");
    }

    @Test
    void joinsFilmsInTheirOrder() {
        service.media = new MediaSummary(
                service.media.length(), service.media.picture(), 1, 1, 0, Optional.empty(), Optional.empty());

        assertThat(settingsOf("join b.mkv a.mkv b.mkv --output c.mp4"))
                .isEqualTo(new Settings.Join(EncodeOn.PROCESSOR));

        assertThat(added().inputs()).containsExactly(full("b.mkv"), full("a.mkv"), full("b.mkv"));
        assertThat(added().output()).isEqualTo(full("c.mp4"));
        assertThat(added().length()).isEqualTo(service.media.length().map(length -> length.multipliedBy(3)));
        assertThat(out.toString()).contains("Subtitles are left out.", "Job 1 is waiting: b.mkv and 2 more");
        assertThat(settingsOf("join b.mkv a.mkv --graphics-card --output c.mp4"))
                .isEqualTo(new Settings.Join(EncodeOn.GRAPHICS_CARD));
    }

    @Test
    void saysWhichFilmCantBeJoined() {
        service.refusal = Optional.of(Refusal.UNREADABLE_INPUT);

        assertThat(run("join", "gone.mkv", "a.mkv", "--output", "c.mp4")).isEqualTo(1);

        assertThat(err.toString()).startsWith("gone.mkv: ");
        assertThat(service.requests(Request.Submit.class)).isEmpty();
    }

    private static String full(String name) {
        return Path.of(name).toAbsolutePath().toString();
    }

    @Test
    void namesTheFirstOfSeveralFilesAtTheEnd() {
        addJob(JobStatus.COMPLETED);
        service.numberOfNext = 1;
        service.outputs = List.of("/films/p-1.jpg", "/films/p-2.jpg", "/films/p-3.jpg");

        assertThat(run("thumbnail", "a.mkv", "p.jpg", "--count", "3")).isZero();
        assertThat(out.toString()).contains("It makes /films/p-1.jpg and 2 more.");
        assertThat(run("thumbnail", "a.mkv", "p.jpg", "--count", "3", "--wait")).isZero();

        assertThat(out.toString()).contains("Job 1 completed: /films/p-1.jpg and 2 more");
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
    void waitsForTheEnd(JobStatus end, int exitCode) {
        service.numberOfNext = 1;
        addJob(end);

        assertThat(run("start", "a.mkv", "b.mp4", "--wait")).isEqualTo(exitCode);

        assertThat(end == JobStatus.COMPLETED ? out.toString() : err.toString())
                .contains("Job 1 " + end.name().toLowerCase(Locale.ROOT) + ": ");
    }

    @Test
    void listsJobs() {
        addJob(JobStatus.COMPLETED);
        addJob(JobStatus.RUNNING);
        addJob(JobStatus.WAITING);

        assertThat(run("list")).isZero();

        assertThat(out.toString().lines()).containsExactly(
                " 1  completed        -  holiday.mkv",
                " 2  running       60 %  holiday.mkv",
                " 3  waiting          -  holiday.mkv");
    }

    @Test
    void showsOneJobAndTheService() {
        addJob(JobStatus.RUNNING);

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

        assertThat(err.toString()).startsWith("what happened");
        assertThat(out.toString()).isEmpty();
    }

    @Test
    void reportsInterruptedJobsWhenItStartsTheService() {
        service.interrupted = 2;
        assertThat(run("start", "a.mkv", "b.mp4")).isZero();
        assertThat(err.toString()).isEmpty();

        service.startResult = StartResult.STARTED;
        assertThat(run("start", "a.mkv", "b.mp4")).isZero();
        assertThat(err.toString()).contains("ended unexpectedly. 2 jobs were interrupted: metopsis list");
    }

    @Test
    void saysWhatIsWrongWithTheList() {
        service.damagedList = Optional.of("/home/jobs-damaged.dat");
        service.isListSaved = false;
        assertThat(run("list")).isZero();
        assertThat(err.toString()).contains(
                "was damaged, so it started empty. The damaged file: /home/jobs-damaged.dat",
                "can't be saved, so no job starts");
    }

    @Test
    void clearsTheList() {
        assertThat(run("clear")).isZero();
        assertThat(service.requests(Request.Clear.class)).hasSize(1);
        assertThat(out.toString()).contains("off the list").doesNotContain("stay until");
        service.kept = 1;
        service.isListSaved = false;
        assertThat(run("clear")).isZero();
        assertThat(out.toString()).contains("1 interrupted job stays until FFmpeg has finished writing.");
        assertThat(err.toString()).contains("these jobs come back");
        service.isRunning = false;
        assertThat(run("clear")).isEqualTo(3);
        assertThat(err.toString()).contains("metopsis service start").doesNotContain("go on then");
        service.hasCrashed = true;
        assertThat(run("list")).isEqualTo(3);
        assertThat(err.toString()).contains("go on then");
    }

    @Test
    void saysWhatAnInterruptedJobLeft() {
        addJob(JobStatus.INTERRUPTED);
        assertThat(run("status", "1")).isZero();
        assertThat(out.toString()).contains("The file may be incomplete.");
    }

    @Test
    void saysIfACancelledJobMayComeBack() {
        addJob(JobStatus.WAITING);
        service.isListSaved = false;
        assertThat(run("stop", "--all")).isZero();
        assertThat(err.toString()).contains("these jobs come back");
    }

    @Test
    void waitingEndsWithTheService() {
        service.lateDetails = Optional.of(new ServiceException(new Answer.Refused(Refusal.UNKNOWN_JOB, "1")));
        service.runAfterProblem = "another run";
        assertThat(run("start", "a.mkv", "b.mp4", "--wait")).isEqualTo(1);
        assertThat(err.toString()).contains("The service has ended before job", "metopsis status");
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
        addJob(JobStatus.COMPLETED);
        service.numberOfNext = 1;
        service.lateDetails = Optional.of(new ServiceException(problem, "late"));

        assertThat(run("start", "a.mkv", "b.mp4", "--wait")).isZero();
        assertThat(service.requests(Request.Details.class)).hasSize(2);
    }
}
