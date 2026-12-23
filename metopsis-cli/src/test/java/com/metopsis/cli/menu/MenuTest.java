package com.metopsis.cli.menu;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.FakeService;
import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.IfTaken;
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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class MenuTest {

    private static final Key ENTER = Key.Special.ENTER;
    private static final Key ESCAPE = Key.Special.ESCAPE;
    private static final Key UP = Key.Special.UP;
    private static final Key DOWN = Key.Special.DOWN;
    private static final Key TAB = Key.Special.TAB;

    @TempDir
    private Path folder;

    private Path film;
    private MenuDriver driver;
    private FakeService service;

    @BeforeEach
    void openMenu() throws IOException {
        Path home = Files.createDirectory(folder.resolve("home"));
        Path films = Files.createDirectory(folder.resolve("films"));
        film = Files.writeString(films.resolve("holiday.mkv"), "");
        Files.writeString(films.resolve("concert.mkv"), "");
        Files.writeString(films.resolve("notes.txt"), "");
        driver = new MenuDriver(home);
        service = driver.service;
    }

    private MenuDriver openFilms() {
        driver.start().type("n").press(new Key.Pasted(film.getParent().toString()));
        return driver;
    }

    private List<NewJob> added() {
        return service.requests(Request.Submit.class).stream().map(Request.Submit::job).toList();
    }

    private String output(String name) {
        return film.resolveSibling(name).toString();
    }

    @Test
    void addsAJobWithThreeKeysAndASearch() {
        openFilms().type("hol").press(ENTER, ENTER);

        assertThat(added()).containsExactly(new NewJob(
                film.toString(), output("holiday.mp4"), IfTaken.NUMBER, Goal.EVERYWHERE.settings(),
                service.media.length()));
        assertThat(driver.screen()).contains("holiday.mkv", "New job");
    }

    @Test
    void showsMediaFilesOnlyAndFindsThem() {
        assertThat(openFilms().screen()).contains("holiday.mkv", "concert.mkv").doesNotContain("notes.txt");
        assertThat(driver.type("CON").screen()).contains("concert.mkv").doesNotContain("holiday.mkv");
        assertThat(driver.type("xyz").screen()).contains("Nothing here has \"CONxyz\" in its name.");
        assertThat(driver.press(ESCAPE).screen()).contains("holiday.mkv");
        assertThat(driver.press(ESCAPE).screen()).contains("+ New job");
    }

    @Test
    void addsOneJobForEachSelectedFile() {
        openFilms().press(TAB, TAB);
        assertThat(driver.screen()).contains("2 files selected");

        assertThat(driver.screen()).contains("Next: what to do with them.");

        driver.press(ENTER, DOWN, DOWN, DOWN, ENTER);
        assertThat(driver.screen()).contains("one file next to each original").doesNotContain("C  name");
        driver.press(DOWN, ENTER);

        assertThat(added()).extracting(NewJob::output)
                .containsExactlyInAnyOrder(output("holiday.mp3"), output("concert.mp3"));
        assertThat(added()).extracting(NewJob::settings).containsOnly(new Settings.Audio());
    }

    @Test
    void takesAFileThatIsDraggedIn() {
        driver.start().type("n").press(new Key.Pasted('"' + film.toString() + '"'));

        assertThat(driver.screen()).contains("What do you want?", "holiday.mkv");
    }

    @Test
    void keepsTextThatIsPastedInParts() {
        openFilms();
        driver.holdAnswers = true;
        driver.press(new Key.Pasted("https://example.com/"), new Key.Pasted("live/film")).type(".m3u8");
        driver.holdAnswers = false;
        assertThat(driver.pass().screen()).contains("https://example.com/live/film.m3u8");
    }

    @Test
    void findsAPathThatIsPastedInParts() {
        openFilms();
        driver.holdAnswers = true;
        String path = film.toString();
        driver.press(new Key.Pasted(path.substring(0, 6)), new Key.Pasted(path.substring(6)));
        driver.holdAnswers = false;
        assertThat(driver.pass().screen()).contains("What do you want?", "holiday.mkv");
    }

    @Test
    void leavesOutFoldersAmongDraggedFiles() {
        openFilms().press(new Key.Pasted('"' + folder.toString() + "\" \"" + film + '"'));
        assertThat(driver.screen()).contains("Folders can't be selected together with files.");
        assertThat(driver.pass(Duration.ofSeconds(6)).screen()).contains("1 file selected");
    }

    @Test
    void runsAJobWithoutEndingAgainWithTheUsualOne() {
        service.output = "/films/result";
        driver.addJob(JobStatus.FAILED, "holiday.mkv", 0);
        driver.start().press(DOWN).type("r").press(DOWN, DOWN, DOWN, DOWN, DOWN, DOWN);

        assertThat(driver.screen()).doesNotContain("holidayresult");
        assertThat(Before.of(service.settings, service.output).ending()).isEmpty();
    }

    @Test
    void aSlowDiskIsNotTakenForAServiceThatHangs() {
        driver.addJob(JobStatus.FAILED, "holiday.mkv", 0);
        driver.start().press(DOWN);
        service.lateDetails = Optional.of(new ServiceException(Problem.TOO_SLOW, "This takes very long."));

        assertThat(driver.type("r").screen()).contains("This takes very long.", "holiday.mkv");
        assertThat(driver.pass().screen()).contains("holiday.mkv");
    }

    @Test
    void aServiceThatHangsWhileItEndsIsReported() {
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.5);
        service.isSlowToEnd = true;
        driver.start().press(UP, ENTER, DOWN, DOWN, ENTER).type("y");
        service.problem = Optional.of(new ServiceException(
                Problem.NO_ANSWER, "The service doesn't answer.", service.service(), null));

        assertThat(driver.pass(Duration.ofSeconds(30)).screen()).contains("Stopping the job");
        assertThat(driver.pass(Duration.ofSeconds(11)).screen()).contains("doesn't answer", "process 4711");
    }

    @Test
    void findsDraggedFilesInText() throws IOException {
        Path space = Files.writeString(folder.resolve("a b.mkv"), "");

        assertThat(DraggedText.filesIn(space.toString())).containsExactly(space);
        assertThat(DraggedText.filesIn("\"" + space + "\" " + film)).containsExactly(space, film);
        assertThat(DraggedText.filesIn(film + " nothing")).isEmpty();
        assertThat(DraggedText.filesIn("holiday.mkv")).isEmpty();
    }

    @Test
    void understandsHowTerminalsWriteNames() {
        assertThat(DraggedText.split("/a/my\\ film.mkv '/b/it'\\''s.mkv' \"/c d\"", true))
                .containsExactly("/a/my film.mkv", "/b/it's.mkv", "/c d");
        assertThat(DraggedText.split("C:\\a.mkv \"C:\\b c.mkv\" C:\\Bob's.mkv", false))
                .containsExactly("C:\\a.mkv", "C:\\b c.mkv", "C:\\Bob's.mkv");
    }

    @Test
    void refusesAFileWithoutPictureAndSound() {
        service.media = new MediaSummary(
                Optional.empty(), Optional.empty(), 0, 0, 0, Optional.empty(), Optional.empty());

        assertThat(openFilms().type("hol").press(ENTER).screen())
                .contains("Which file?", "holiday.mkv: It has neither a picture nor sound.");
    }

    @Test
    void offersOnlyWhatFitsTheFile() {
        service.media = new MediaSummary(
                Optional.empty(), Optional.empty(), 1, 0, 0, Optional.empty(), Optional.empty());

        openFilms().press(ENTER);

        assertThat(driver.screen()).doesNotContain("For a phone", "Make it smaller").contains("sound");
    }

    @Test
    void makesAFolderForStreaming() {
        openFilms().type("hol").press(ENTER, UP, UP, UP);
        assertThat(driver.screen()).contains("holiday-stream", "master.m3u8").doesNotContain("left out");

        driver.type("c").press(ENTER);

        assertThat(added()).singleElement().satisfies(job -> {
            assertThat(job.output()).isEqualTo(output("holiday-stream"));
            assertThat(job.settings()).isEqualTo(new Settings.Streaming());
        });
    }

    @Test
    void switchesToTheGraphicsCard() {
        openFilms().type("hol").press(ENTER).type("g");
        assertThat(driver.screen()).contains("Now on the graphics card: much faster, larger file.", "card off");
        driver.type("g");
        assertThat(driver.screen()).doesNotContain("on the graphics card:");

        driver.type("g").press(DOWN, ENTER);

        assertThat(added()).singleElement().extracting(NewJob::settings)
                .isEqualTo(Goal.SMALLER.settings().on(EncodeOn.GRAPHICS_CARD));
    }

    @Test
    void offersTheGraphicsCardOnlyForEncodedPictures() {
        openFilms().type("hol").press(ENTER).type("g").press(UP, UP);
        assertThat(driver.screen()).doesNotContain("on the graphics card:", "card on");

        driver.press(ENTER);

        assertThat(added()).singleElement().extracting(NewJob::settings).isEqualTo(Goal.FORMAT.settings());
    }

    @Test
    void keepsTheGraphicsCardForAnotherNameAndForOwnSettings() {
        openFilms().type("hol").press(ENTER).type("gc").press(ENTER);
        assertThat(added().getFirst().settings()).isEqualTo(Goal.EVERYWHERE.settings().on(EncodeOn.GRAPHICS_CARD));

        driver.type("n").press(new Key.Pasted(film.toString())).type("g").press(UP, ENTER);
        assertThat(driver.screen()).contains("Encode on", "Graphics card, faster");
        driver.press(DOWN, DOWN, Key.Special.RIGHT);
        assertThat(driver.screen()).contains("Processor, smaller file");
        driver.press(Key.Special.RIGHT, DOWN, DOWN, DOWN, ENTER);
        assertThat(added().getLast().settings()).isEqualTo(Goal.EVERYWHERE.settings().on(EncodeOn.GRAPHICS_CARD));
    }

    @Test
    void runsAJobOnTheGraphicsCardAgain() {
        service.settings = Goal.SMALLER.settings().on(EncodeOn.GRAPHICS_CARD);
        driver.addJob(JobStatus.STOPPED, "holiday.mkv", 0.5);
        driver.start().press(DOWN, ENTER);
        assertThat(driver.screen()).contains("normal quality, on the graphics card; AAC");

        driver.type("r");
        assertThat(driver.screen()).contains("What do you want?", "on the graphics card:");
        driver.press(ENTER);

        assertThat(added()).singleElement().extracting(NewJob::settings).isEqualTo(service.settings);
    }

    @Test
    void takesTheProcessorAfterARefusalWithOneKey() {
        openFilms().type("hol").press(ENTER).type("g");
        service.refusal = Optional.of(Refusal.NO_GRAPHICS_CARD);
        driver.press(ENTER);
        assertThat(driver.screen()).contains("No NVIDIA card can encode this now. G takes the processor.");

        driver.type("g").press(ENTER);

        assertThat(added().getLast().settings()).isEqualTo(Goal.EVERYWHERE.settings());
    }

    @Test
    void takesAnotherNameForAFolderAndReplacesItOnlyAfterYes() {
        openFilms().type("hol").press(ENTER, UP, UP, UP).type("c").type(" 2");
        service.refusal = Optional.of(Refusal.OUTPUT_EXISTS);
        driver.press(ENTER);
        assertThat(driver.screen()).contains("exists already. Replace it?");
        driver.type("y");

        assertThat(added()).extracting(NewJob::ifTaken).containsExactly(IfTaken.REFUSE, IfTaken.REPLACE);
        assertThat(added()).extracting(NewJob::output).containsOnly(output("holiday-stream 2"));
    }

    @Test
    void addsUpTheFilesOfAFolder() throws IOException {
        Path stream = Files.createDirectories(folder.resolve("stream").resolve("video-360p")).getParent();
        Files.write(stream.resolve("master.m3u8"), new byte[1_000_000]);
        Files.write(stream.resolve("video-360p").resolve("00000.m4s"), new byte[4_000_000]);
        service.settings = new Settings.Streaming();
        service.output = stream.toString();
        driver.addJob(JobStatus.COMPLETED, "holiday.mkv", 1);
        driver.start().press(DOWN, ENTER);
        assertThat(driver.pass().screen()).contains("5.0 MB");
    }

    @Test
    void runsAJobForStreamingAgain() {
        service.settings = new Settings.Streaming();
        service.output = "/films/on.the.web";
        driver.addJob(JobStatus.STOPPED, "holiday.mkv", 0.5);
        driver.start().press(DOWN, ENTER);
        assertThat(driver.screen()).contains("The folder ends early, but plays.", "Streaming (HLS)");

        driver.type("r").press(ENTER);

        assertThat(added()).singleElement().extracting(NewJob::settings).isEqualTo(service.settings);
    }

    @Test
    void ownSettingsKeepSoundAndNameInStep() {
        openFilms().type("hol").press(ENTER, UP, ENTER);
        assertThat(driver.screen()).contains("H.264", "holiday-2.mp4");

        driver.press(Key.Special.LEFT);
        assertThat(driver.screen()).contains("No picture", "holiday-2.m4a", "only for H.264");
        driver.press(DOWN, DOWN, DOWN, DOWN, DOWN, ENTER);

        assertThat(added()).singleElement().satisfies(job -> {
            assertThat(job.output()).isEqualTo(output("holiday.m4a"));
            assertThat(job.settings()).isInstanceOfSatisfying(Settings.Codecs.class, codecs -> {
                assertThat(codecs.picture()).isEqualTo(Picture.NONE);
                assertThat(codecs.sound()).isEqualTo(Sound.AAC);
            });
        });
    }

    @Test
    void asksBeforeItReplacesAFile() {
        openFilms().type("hol").press(ENTER).type("c");
        service.refusal = Optional.of(Refusal.OUTPUT_EXISTS);
        driver.press(ENTER);
        assertThat(driver.screen()).contains("exists already. Replace it?");

        driver.type("n");
        assertThat(added()).extracting(NewJob::ifTaken).containsExactly(IfTaken.REFUSE);
        service.refusal = Optional.of(Refusal.OUTPUT_EXISTS);
        driver.press(ENTER).type("y");

        assertThat(added()).extracting(NewJob::ifTaken)
                .containsExactly(IfTaken.REFUSE, IfTaken.REFUSE, IfTaken.REPLACE);
    }

    @Test
    void passesOwnOptionsOn() {
        openFilms().type("hol").press(ENTER).type("x");
        driver.type("-vf \"scale=1280:-2, fps=30\" -an").press(ENTER);

        assertThat(added()).singleElement().extracting(NewJob::settings)
                .isEqualTo(new Settings.Options(List.of("-vf", "scale=1280:-2, fps=30", "-an")));
    }

    @Test
    void stopsOnlyAfterYes() {
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.5);
        driver.start().press(DOWN).type("s").press(ENTER).type("n");
        assertThat(service.requests(Request.StopJob.class)).isEmpty();

        driver.type("sy");

        assertThat(service.requests(Request.StopJob.class)).containsExactly(new Request.StopJob(FakeService.RUN, 1));
    }

    @Test
    void theQuestionGoesWhenTheJobEndsByItself() {
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.5);
        driver.start().press(DOWN).type("s");

        driver.change(0, JobStatus.COMPLETED);
        driver.pass();

        assertThat(driver.screen()).doesNotContain("Stop holiday.mkv").contains("holiday.mkv is done");
    }

    @Test
    void theSelectionStaysOnItsJob() {
        driver.addJob(JobStatus.RUNNING, "first.mkv", 0.5);
        driver.addJob(JobStatus.RUNNING, "second.mkv", 0.5);
        driver.start().press(DOWN);

        driver.change(0, JobStatus.COMPLETED);
        driver.pass().type("r");

        assertThat(driver.screen()).containsPattern("▌ +1 +first.mkv");
    }

    @Test
    void runsAFailedJobAgainAfterTheGoalIsConfirmed() {
        driver.addJob(JobStatus.FAILED, "holiday.mkv", 0);
        driver.start().press(DOWN).type("r");

        assertThat(driver.screen()).contains("What do you want?");
        assertThat(added()).isEmpty();
    }

    @Test
    void runsAJobAgainWithItsOwnOptions() {
        service.settings = new Settings.Options(List.of("-an"));
        driver.addJob(JobStatus.FAILED, "holiday.mkv", 0);
        driver.start().press(DOWN).type("r");
        assertThat(driver.screen()).contains("FFmpeg options", "-an");

        driver.press(ENTER);
        assertThat(added()).singleElement().extracting(NewJob::settings).isEqualTo(service.settings);
    }

    @Test
    void runsAJobAgainWithItsSoundAndEnding() {
        service.output = "/films/holiday.mkv";
        service.settings = new Settings.Codecs(Picture.H264, Quality.HIGH, PictureSize.ORIGINAL, Sound.FLAC);
        driver.addJob(JobStatus.STOPPED, "holiday.mkv", 0.5);
        driver.start().press(DOWN).type("r").press(ENTER);
        assertThat(driver.screen()).contains("FLAC", "High", "holiday-2.mkv");

        driver.press(DOWN, DOWN, DOWN, DOWN, DOWN, ENTER);
        assertThat(added()).singleElement().extracting(NewJob::settings).isEqualTo(service.settings);
        assertThat(added().getFirst().output()).endsWith("holiday.mkv");
    }

    @Test
    void runsAJobAgainWithItsNameAndFolder() throws IOException {
        service.output = output("other/i.mp4");
        startAgain();
        assertThat(driver.screen()).contains("i-2.mp4", "i.mp4 exists already and stays as it is.");
        assertThat(service.requests(Request.FreeName.class)).extracting(Request.FreeName::output)
                .contains(service.output).filteredOn(name -> !name.equals(service.output))
                .noneMatch(name -> name.contains("other"));
        driver.press(ENTER);

        assertThat(added()).singleElement().satisfies(job -> {
            assertThat(job.output()).isEqualTo(service.output);
            assertThat(job.ifTaken()).as("the old file stays").isEqualTo(IfTaken.NUMBER);
        });
    }

    @Test
    void repeatsNoAdditionToAName() throws IOException {
        service.settings = Goal.PHONE.settings();
        service.output = output("other/holiday-phone.mp4");
        startAgain().press(ENTER);

        assertThat(added()).singleElement().extracting(NewJob::output).isEqualTo(service.output);
    }

    @Test
    void repeatsAFolderWithDotsInItsName() throws IOException {
        service.settings = new Settings.Streaming();
        service.output = output("other/on.the.web");
        startAgain().press(ENTER);

        assertThat(added()).singleElement().extracting(NewJob::output).isEqualTo(service.output);
    }

    @Test
    void repeatsOwnSettingsAndOptionsWithTheOldName() throws IOException {
        service.settings = new Settings.Codecs(Picture.H264, Quality.HIGH, PictureSize.ORIGINAL, Sound.FLAC);
        service.output = output("other/i.mkv");
        startAgain().press(ENTER, DOWN, DOWN, DOWN, DOWN, DOWN, ENTER);
        service.settings = new Settings.Options(List.of("-an"));
        driver.press(DOWN).type("r");
        assertThat(driver.screen()).contains("like before: i.mkv");
        driver.press(ENTER);

        assertThat(added()).hasSize(2).extracting(NewJob::output).containsOnly(service.output);
    }

    @Test
    void suggestsTheOldNameOfASeriesAgain() throws IOException {
        service.settings = new Settings.Options(List.of("-r", "1"));
        service.output = output("other/s-%03d.png");
        startAgain().press(ENTER);

        assertThat(added()).singleElement().satisfies(job -> {
            assertThat(job.output()).isEqualTo(service.output);
            assertThat(job.ifTaken()).as("the old pictures stay").isEqualTo(IfTaken.NUMBER);
        });
    }

    /** Nobody can tell which files FFmpeg would replace. */
    @Test
    void neverSuggestsANameThatIsMadeFromTheTime() throws IOException {
        service.settings = new Settings.Options(List.of("-strftime", "1"));
        service.output = output("other/s-%H.png");
        startAgain().press(ENTER);

        assertThat(added()).singleElement().extracting(NewJob::output).asString().endsWith("holiday.png");
    }

    @Test
    void asksBeforeItReplacesASeries() {
        openFilms().type("hol").press(ENTER).type("x");
        driver.type("-r 1").press(DOWN).type("c");
        service.refusal = Optional.of(Refusal.OUTPUT_EXISTS);
        service.existingFile = Optional.of(output("s-001.png"));
        driver.press(ENTER);
        assertThat(driver.screen())
                .contains("s-001.png exists already. Replace all that are in the way?", "replace them");

        driver.type("y");
        assertThat(added()).extracting(NewJob::ifTaken).containsExactly(IfTaken.REFUSE, IfTaken.REPLACE);
    }

    @Test
    void anotherGoalOrALostFolderMakesAUsualName() throws IOException {
        service.output = output("other/i.mp4");
        startAgain().press(DOWN, ENTER);
        service.output = output("gone/i.mp4");
        driver.press(DOWN).type("r").press(ENTER);

        assertThat(added()).hasSize(2).extracting(NewJob::output).allMatch(name -> name.endsWith("holiday.mp4"));
    }

    @Test
    void theOldNameIsOnlyReplacedAfterAQuestion() throws IOException {
        service.output = output("other/i.mp4");
        startAgain().type("c");
        assertThat(driver.screen()).contains("i-2.mp4", "other");
        for (int i = 0; i < "i-2.mp4".length(); i++) {
            driver.press(Key.Special.BACKSPACE);
        }
        service.refuseSubmit = Optional.of(Refusal.OUTPUT_EXISTS);
        driver.type("i.mp4").press(ENTER);
        assertThat(driver.screen()).contains("exists already. Replace it?");
        service.refuseSubmit = Optional.empty();
        driver.type("y");

        assertThat(added()).extracting(NewJob::output).containsExactly(service.output, service.output);
        assertThat(added()).extracting(NewJob::ifTaken).containsExactly(IfTaken.REFUSE, IfTaken.REPLACE);
    }

    /** The third step, after the details of the old job and its input. */
    @Test
    void aLateLookAtTheOldFolderDoesNotTakeOverTheScreen() {
        driver.addJob(JobStatus.INTERRUPTED, "holiday.mkv", 0.5);
        driver.start().press(DOWN);
        driver.holdAnswers = true;
        driver.type("r");
        driver.letOneAnswerCome();
        driver.letOneAnswerCome();
        assertThat(driver.screen()).contains("Looking at it ...");
        driver.press(ESCAPE).type("n");
        driver.holdAnswers = false;

        assertThat(driver.pass().screen()).contains("Which file?");
    }

    private MenuDriver startAgain() throws IOException {
        Files.createDirectories(film.resolveSibling("other"));
        driver.addJob(JobStatus.INTERRUPTED, "holiday.mkv", 0.5);
        return driver.start().press(DOWN).type("r");
    }

    @Test
    void aLateAnswerDoesNotTakeOverTheScreen() {
        driver.addJob(JobStatus.FAILED, "holiday.mkv", 0);
        driver.start().press(DOWN);
        driver.holdAnswers = true;
        driver.type("r");
        assertThat(driver.screen()).contains("Looking at it ...");
        driver.press(ESCAPE).type("n");
        driver.holdAnswers = false;

        assertThat(driver.pass().screen()).contains("Which file?");
    }

    @Test
    void addsAnEndingOnlyToNamesWithoutOne() {
        openFilms().type("hol").press(ENTER).type("c");
        for (int i = 0; i < 20; i++) {
            driver.press(Key.Special.BACKSPACE);
        }
        driver.type("Trip 2.5").press(ENTER);
        assertThat(added().getLast().output()).endsWith("Trip 2.5.mp4");
    }

    @Test
    void clearsFinishedJobsAfterAQuestion() {
        driver.addJob(JobStatus.COMPLETED, "done.mkv", 1);
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.5);
        driver.start().press(UP, ENTER, DOWN, ENTER);
        assertThat(driver.screen()).contains("Take the finished job off the list? The files stay.");

        driver.type("y");
        assertThat(driver.pass().screen()).contains("holiday.mkv").doesNotContain("done.mkv");
        driver.press(UP, ENTER, DOWN, ENTER);
        assertThat(driver.screen()).contains("No job has finished.");
    }

    @Test
    void reportsACrashOnlyOnce() {
        driver.start();
        service.isRunning = false;
        service.hasCrashed = true;
        driver.pass();

        assertThat(driver.press(ENTER).screen()).contains("Nothing to do yet");
    }

    @Test
    void waitsUntilTheServiceHasFinishedItsFiles() {
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.5);
        service.isSlowToEnd = true;
        driver.start().press(UP, ENTER, DOWN, DOWN, ENTER).type("y");
        assertThat(driver.pass().screen()).contains("Stopping the job and finishing its file");

        service.isRunning = false;
        assertThat(driver.pass().screen()).contains("The service isn't running");
    }

    @Test
    void restartsAnotherVersionEvenIfItHasEndedMeanwhile() {
        driver.start();
        service.problem = Optional.of(new ServiceException(Problem.OTHER_VERSION, "another"));
        driver.pass();
        service.problem = Optional.empty();
        service.isRunning = false;

        assertThat(driver.press(DOWN, ENTER).type("y").screen()).contains("Nothing to do yet");
    }

    @Test
    void stopsTheServiceAndDoesNotStartItAgain() {
        driver.start().press(UP, ENTER, DOWN, DOWN, ENTER).type("y");

        assertThat(service.requests(Request.StopService.class)).containsExactly(new Request.StopService(true));
        assertThat(driver.pass(Duration.ofMinutes(1)).screen()).contains("The service isn't running");
        assertThat(service.isRunning).isFalse();
    }

    @Test
    void asksOncePerSecond() {
        driver.start();
        int before = service.requests(Request.Jobs.class).size();
        for (int i = 0; i < 40; i++) {
            driver.pass(Duration.ofMillis(125));
        }
        assertThat(service.requests(Request.Jobs.class)).hasSize(before + 5);
    }

    @Test
    void standsStillIfNothingMovesOrMovementIsOff() {
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.5);
        String before = driver.start().screen();

        assertThat(driver.pass(Duration.ofMillis(125)).screen()).isEqualTo(before);
    }

    @Test
    void countsJobsThatGoOnWhenItCloses() {
        driver.addJob(JobStatus.RUNNING, "a.mkv", 0.5);
        driver.addJob(JobStatus.WAITING, "b.mkv", 0);
        driver.start().type("q");

        assertThat(driver.menu.isClosed()).isTrue();
        assertThat(driver.menu.unfinishedJobs()).isEqualTo(2);
    }

    @Test
    void ctrlCClosesTheMenuEverywhere() {
        openFilms().press(Key.Special.INTERRUPT);

        assertThat(driver.menu.isClosed()).isTrue();
    }

    @Test
    void namesCannotSendCommandsToTheTerminal() {
        driver.addJob(JobStatus.RUNNING, "evil\u001b[2J\u202Egnp.mkv", 0.5);

        assertThat(driver.start().screen()).doesNotContain("\u001b", "\u202E").contains("evil");
    }

    private static final int PICTURES = 4;
    private static final int PART = 5;

    /** For one film: opens the entry with this index. */
    private MenuDriver openRecipe(int index) {
        openFilms().type("hol").press(ENTER);
        for (int i = 0; i < index; i++) {
            driver.press(DOWN);
        }
        return driver.press(ENTER);
    }

    private MenuDriver down(int times) {
        for (int i = 0; i < times; i++) {
            driver.press(DOWN);
        }
        return driver;
    }

    private NewJob job(String output, Settings settings, Optional<Duration> length) {
        return new NewJob(film.toString(), output(output), IfTaken.NUMBER, settings, length);
    }

    @Test
    void takesTheSoundOutUnderAnotherName() {
        openRecipe(3).press(DOWN, DOWN);
        assertThat(driver.screen()).contains("holiday-2.flac", "holiday.flac exists already and stays as it is.");
        driver.type("c").type("x").press(ENTER);

        assertThat(added()).containsExactly(new NewJob(
                film.toString(), output("holiday-2.flacx"), IfTaken.REFUSE, new Settings.Audio(),
                service.media.length()));
    }

    @Test
    void makesOnePictureOrSeveral() {
        openRecipe(PICTURES).press(DOWN, DOWN, DOWN, DOWN, ENTER);
        driver.type("n").press(new Key.Pasted(film.toString()));
        down(PICTURES).press(ENTER, DOWN);
        driver.type("1:30").press(DOWN, Key.Special.RIGHT, Key.Special.RIGHT, ENTER, ENTER, ENTER);
        driver.type("n").press(new Key.Pasted(film.toString()));
        down(PICTURES).press(ENTER, Key.Special.RIGHT, Key.Special.RIGHT);
        assertThat(driver.screen()).contains("Makes 10 files, with numbers", "spread over the whole film");
        driver.press(UP, ENTER);

        assertThat(added()).containsExactly(
                job("holiday.jpg", new Settings.OnePicture(Optional.empty(), Optional.empty()), Optional.empty()),
                job("holiday.jpg", new Settings.OnePicture(Optional.of(Duration.ofSeconds(90)), Optional.of(640L)),
                        Optional.empty()),
                job("holiday.jpg", new Settings.Pictures(10, Optional.empty()), Optional.empty()));
        assertThat(service.requests(Request.FreeName.class)).extracting(Request.FreeName::settings)
                .as("the number decides which names are free").contains(new Settings.Pictures(10, Optional.empty()));
    }

    @ParameterizedTest
    @CsvSource({"false, 90", "true, 7"})
    void typingReplacesASuggestedTimeAndBackspaceChangesIt(boolean changes, int seconds) throws IOException {
        service.settings = new Settings.Trim(
                Duration.ofSeconds(5), Optional.of(Duration.ofSeconds(9)), Cut.EXACT, EncodeOn.PROCESSOR);
        startAgain();
        typeTime(changes);
        driver.press(DOWN).press(new Key.Pasted("2:0")).type("0").press(UP, UP, ENTER);

        assertThat(added()).extracting(NewJob::settings).containsExactly(new Settings.Trim(
                Duration.ofSeconds(seconds), Optional.of(Duration.ofMinutes(2)), Cut.EXACT, EncodeOn.PROCESSOR));
    }

    @ParameterizedTest
    @CsvSource({"false, 90", "true, 7"})
    void typingReplacesTheSuggestedTimeOfAPicture(boolean changes, int seconds) throws IOException {
        service.settings = new Settings.OnePicture(Optional.of(Duration.ofSeconds(5)), Optional.empty());
        startAgain().press(DOWN);
        typeTime(changes);
        driver.press(UP, UP, ENTER);

        assertThat(added()).extracting(NewJob::settings)
                .containsExactly(new Settings.OnePicture(Optional.of(Duration.ofSeconds(seconds)), Optional.empty()));
    }

    private void typeTime(boolean changes) {
        if (changes) {
            driver.press(Key.Special.BACKSPACE).type("7");
        } else {
            driver.type("1:30");
        }
    }

    @Test
    void showsALongReasonInTwoLines() {
        service.refuseSubmit = Optional.of(Refusal.INVALID);
        service.existingFile = Optional.of("The picture of holiday.mkv ends at 52:11, so no part can start at 1:00:00. "
                + "Choose an earlier start.");

        openRecipe(PART).type("1:00:00").press(UP, ENTER);

        assertThat(driver.screen().replaceAll("\\s+", " "))
                .contains("ends at 52:11, so no part can start at 1:00:00. Choose an earlier start.");
        assertThat(driver.pass(Duration.ofMinutes(1)).screen()).doesNotContain("52:11");
    }

    /** Files that were copied together often have the same time. */
    @Test
    void sortsFilesOfTheSameTimeByName() throws IOException {
        for (String name : List.of("Zoo.mkv", "alps.mkv")) {
            Files.writeString(film.resolveSibling(name), "");
        }
        FileTime time = FileTime.from(MenuDriver.NOON);
        for (String name : List.of("Zoo.mkv", "alps.mkv", "holiday.mkv", "concert.mkv")) {
            Files.setLastModifiedTime(film.resolveSibling(name), time);
        }
        Files.setLastModifiedTime(film.resolveSibling("holiday.mkv"), FileTime.from(MenuDriver.NOON.plusSeconds(1)));

        assertThat(openFilms().screen()).containsSubsequence("holiday.mkv", "alps.mkv", "concert.mkv", "Zoo.mkv");
    }

    @Test
    void cutsOutAPart() {
        openRecipe(PART).press(Key.Special.BACKSPACE).type("5").press(DOWN).type("1:00").press(DOWN, DOWN)
                .press(Key.Special.LEFT, DOWN, DOWN, ENTER);
        driver.type("n").press(new Key.Pasted(film.toString()));
        down(PART).press(ENTER, DOWN).type("60").press(DOWN, Key.Special.RIGHT);
        assertThat(driver.screen()).contains(
                "No loss of quality. It can start a few seconds before the time you typed.", "nothing is encoded");
        driver.press(UP, UP, UP, ENTER);

        assertThat(added()).containsExactly(
                job("holiday-part.mkv", new Settings.Trim(Duration.ofSeconds(5), Optional.of(Duration.ofMinutes(1)),
                        Cut.EXACT, EncodeOn.GRAPHICS_CARD), Optional.of(Duration.ofSeconds(55))),
                job("holiday-part.mkv", new Settings.Trim(Duration.ZERO, Optional.of(Duration.ofMinutes(1)),
                        Cut.FAST, EncodeOn.PROCESSOR), Optional.of(Duration.ofMinutes(1))));
    }

    @Test
    void saysWhatIsWrongWithATime() {
        openRecipe(PART).press(UP, ENTER);
        assertThat(driver.screen()).contains("Say where the part starts or ends.").containsPattern("▌ +From");
        driver.press(DOWN).type("1,5").press(UP, UP, ENTER);
        assertThat(driver.screen())
                .contains("This isn't a time: 1,5. Write 1:30, or 90 for seconds.").containsPattern("▌ +To");
        driver.press(Key.Special.BACKSPACE, Key.Special.BACKSPACE, Key.Special.BACKSPACE).type("0")
                .press(UP, UP, ENTER);
        assertThat(driver.screen()).contains("The end must be after the start.").containsPattern("▌ +To");

        assertThat(added()).isEmpty();
        driver.press(ESCAPE, UP, ENTER, DOWN).type("x").press(UP, UP, ENTER);
        assertThat(driver.screen()).contains("This isn't a time: ", "x. Write 1:30").containsPattern("▌ +At");
    }

    @Test
    void offersAFastCutOnlyWhereItWorks() {
        service.media = new MediaSummary(
                service.media.length(), service.media.picture(), 1, 1, 0, Optional.empty(), Optional.empty());
        openRecipe(PART).press(DOWN, DOWN, Key.Special.RIGHT);

        assertThat(driver.screen()).contains("Exact, takes longer", "Subtitles are left out.")
                .doesNotContain("No loss of quality");
    }

    @Test
    void cutsSoundFilesToo() throws IOException {
        Path song = Files.writeString(film.resolveSibling("song.MP3"), "");
        service.media = new MediaSummary(
                Optional.of(Duration.ofMinutes(3)), Optional.empty(), 1, 0, 0, Optional.empty(), Optional.of(".mp3"));
        driver.start().type("n").press(new Key.Pasted(song.toString()), DOWN, DOWN, ENTER);
        assertThat(driver.screen()).contains("song-part-2.mp3").doesNotContain("Encode on");

        driver.press(DOWN).type("9");
        assertThat(driver.screen()).contains("the sound ends at 3:00");
        driver.press(UP, UP, ENTER);

        assertThat(added()).singleElement().extracting(NewJob::output).isEqualTo(output("song-part.mp3"));
    }

    @Test
    void joinsFilmsInTheOrderTheUserWants() {
        openFilms().press(TAB, TAB, ENTER, DOWN, DOWN, DOWN, DOWN, ENTER);
        assertThat(driver.screen()).containsPattern("▌ +1 +concert.mkv").contains("concert-joined-2.mp4");

        driver.type("u").type("d").type("d");
        assertThat(driver.screen()).containsPattern("▌ +2 +concert.mkv").contains("holiday-joined-2.mp4");
        driver.type("g").press(ENTER);

        assertThat(added()).containsExactly(new NewJob(
                List.of(film.toString(), output("concert.mkv")), output("holiday-joined.mp4"), IfTaken.NUMBER,
                new Settings.Join(EncodeOn.GRAPHICS_CARD),
                service.media.length().map(length -> length.multipliedBy(2))));
        assertThat(driver.screen()).contains("holiday.mkv and 1 more waits for its turn.");
    }

    @Test
    void joinsUnderAnotherNameAndAsksBeforeItReplaces() {
        openFilms().press(TAB, TAB, ENTER, DOWN, DOWN, DOWN, DOWN, ENTER).type("c");
        assertThat(driver.screen()).contains("concert.mkv and 1 more   Join into one film");
        service.refusal = Optional.of(Refusal.OUTPUT_EXISTS);
        driver.press(ENTER).type("y");

        assertThat(added()).extracting(NewJob::ifTaken).containsExactly(IfTaken.REFUSE, IfTaken.REPLACE);
        assertThat(added()).allSatisfy(job -> assertThat(job.inputs()).hasSize(2));
    }

    @Test
    void joinsOnTheProcessorAfterARefusal() {
        openFilms().press(TAB, TAB, ENTER, DOWN, DOWN, DOWN, DOWN, ENTER).type("g");
        service.refusal = Optional.of(Refusal.NO_GRAPHICS_CARD);
        assertThat(driver.press(ENTER).screen()).contains("G takes the processor.").doesNotContain("concert.mkv: ");
        driver.type("g").press(ENTER);
        assertThat(added().getLast().settings()).isEqualTo(new Settings.Join(EncodeOn.PROCESSOR));
    }

    @ParameterizedTest
    @MethodSource
    void runsARecipeAgain(Settings settings, String name, int toStart, List<String> seen) throws IOException {
        service.settings = settings;
        service.output = output("other/" + name);
        if (settings instanceof Settings.Join) {
            service.inputs = List.of("/films/b.mkv", "/films/a.mkv", "/films/b.mkv");
        }
        startAgain();
        assertThat(driver.screen()).contains(seen);
        for (int i = 0; i < toStart; i++) {
            driver.press(UP);
        }
        driver.press(ENTER);

        assertThat(added()).singleElement().satisfies(job -> {
            assertThat(job.settings()).isEqualTo(settings);
            assertThat(job.output()).isEqualTo(service.output);
            assertThat(job.inputs()).isEqualTo(service.inputs);
            assertThat(job.ifTaken()).isEqualTo(IfTaken.NUMBER);
        });
    }

    static List<Arguments> runsARecipeAgain() {
        Optional<Duration> minute = Optional.of(Duration.ofMinutes(1));
        return List.of(
                Arguments.of(new Settings.Audio(), "i.mp3", 0, List.of("Only the sound", "i-2.mp3")),
                Arguments.of(new Settings.Audio(), "i.opus", 0, List.of("OPUS   like before")),
                Arguments.of(new Settings.OnePicture(minute, Optional.of(500L)), "i.png", 1,
                        List.of("1:00", "At most 500 wide", "i-2.png")),
                Arguments.of(new Settings.OnePicture(Optional.empty(), Optional.empty()), "i.png", 1,
                        List.of("Like the film")),
                Arguments.of(new Settings.Pictures(12, Optional.of(4000L)), "i.png", 1,
                        List.of("12", "At most 4000 wide")),
                Arguments.of(new Settings.Trim(Duration.ofMillis(1500), minute, Cut.FAST, EncodeOn.PROCESSOR),
                        "i.webm", 1, List.of("0:01.5", "1:00", "Very fast", "i-2.webm")),
                Arguments.of(new Settings.Trim(Duration.ofSeconds(1), Optional.empty(), Cut.EXACT,
                        EncodeOn.GRAPHICS_CARD), "i.mov", 1, List.of("0:01", "Graphics card", "i-2.mov")),
                Arguments.of(new Settings.Join(EncodeOn.GRAPHICS_CARD), "i.mkv", 0,
                        List.of("1   b.mkv", "2   a.mkv", "3   b.mkv", "i-2.mkv", "card off")));
    }

    @Test
    void saysWhichFilmIsMissingWhenAJobRunsAgain() throws IOException {
        service.settings = new Settings.Join(EncodeOn.PROCESSOR);
        service.inputs = List.of("/films/gone.mkv", "/films/b.mkv");
        driver.addJob(JobStatus.FAILED, "gone.mkv and 1 more", 0);
        driver.start().press(DOWN);
        service.refusal = Optional.of(Refusal.UNREADABLE_INPUT);
        driver.holdAnswers = true;
        driver.type("r");
        service.refusal = Optional.empty();
        driver.letOneAnswerCome();
        service.refusal = Optional.of(Refusal.UNREADABLE_INPUT);
        driver.holdAnswers = false;

        assertThat(driver.pass().screen()).contains("gone.mkv: ");
        assertThat(added()).isEmpty();
    }

    @Test
    void saysWhatStoppingLeavesOfPictures() {
        service.settings = new Settings.Pictures(5, Optional.empty());
        driver.addJob(JobStatus.STOPPED, "holiday.mkv", 0);
        driver.start().press(DOWN, ENTER);
        assertThat(driver.screen()).contains("Pictures are missing.").doesNotContain("plays");
        driver.change(0, JobStatus.ABORTED);
        assertThat(driver.pass().screen()).contains("Pictures are missing or damaged.");
    }

    /** From a recipe back to the other goals, which make files of their own kind. */
    @Test
    void goesBackFromARecipeToAllGoals() throws IOException {
        service.settings = new Settings.OnePicture(Optional.empty(), Optional.empty());
        service.output = output("other/i.jpg");
        startAgain().press(ESCAPE);
        assertThat(driver.screen()).contains("What do you want?").containsPattern("▌ +Pictures from it");
        driver.press(UP, UP, UP, UP, UP, ENTER);
        assertThat(driver.screen()).contains("Your own settings", "holiday-2.mp4");
    }

    /** Whatever is pressed, nothing breaks. Descriptions may only be cut off in a narrow window. */
    @Test
    void survivesAnyKeys() {
        Random random = new Random(42);
        List<Key> keys = List.of(
                UP, DOWN, ENTER, ENTER, ENTER, ESCAPE, TAB, Key.Special.LEFT, Key.Special.RIGHT, Key.Special.PAGE_UP,
                Key.Special.PAGE_DOWN, Key.Special.BACKSPACE, new Key.Typed("n"), new Key.Typed("s"),
                new Key.Typed("y"), new Key.Typed("r"), new Key.Typed("c"), new Key.Typed("x"), new Key.Typed("你"),
                new Key.Typed("u"), new Key.Typed("d"), new Key.Typed("g"), new Key.Typed("5"), new Key.Typed(":"),
                new Key.Typed("\""), new Key.Pasted(film.toString()), new Key.Pasted("/none and this"));
        driver.addOneOfEach();
        openFilms();
        for (int i = 0; i < 6_000; i++) {
            if (i % 500 == 0) {
                driver.resize(50 + random.nextInt(80), 14 + random.nextInt(30));
            }
            if (random.nextInt(50) == 0) {
                service.refusal = Optional.of(Refusal.values()[random.nextInt(Refusal.values().length)]);
            }
            if (random.nextInt(50) == 0) {
                service.media = new MediaSummary(
                        service.media.length(),
                        Optional.of(new MediaSummary.Frame(1920, 1080, true)).filter(_ -> random.nextBoolean()),
                        random.nextInt(3), 1, random.nextInt(2), Optional.empty(),
                        Optional.of(".mkv").filter(_ -> random.nextBoolean()));
            }
            driver.press(keys.get(random.nextInt(keys.size())));
            if (random.nextInt(5) == 0) {
                driver.pass();
            }
            List<Line> lines = driver.menu.draw();
            if (driver.menu.width() >= 80) {
                assertThat(lines.stream().filter(line -> line.width() > driver.menu.width()).map(Line::text)).isEmpty();
            }
        }
    }
}
