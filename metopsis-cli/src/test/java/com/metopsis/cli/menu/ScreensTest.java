package com.metopsis.cli.menu;

import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.Writer;
import java.time.Duration;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Settings;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares whole screens with the files in {@code src/test/resources}. A screen that differs is written to {@code
 * target/screens}: if the change is wanted, copy it from there.
 */
class ScreensTest {

    private static final Path DIFFERENT = Path.of("target", "screens");
    private static final Key ENTER = Key.Special.ENTER;
    private static final Key DOWN = Key.Special.DOWN;

    @TempDir
    private Path home;

    private MenuDriver driver;

    @BeforeEach
    void openMenu() {
        driver = new MenuDriver(home);
    }

    @Test
    void emptyList() throws IOException {
        assertScreen("home-empty", driver.start());
    }

    @Test
    void allStates() throws IOException {
        driver.addOneOfEach();
        assertScreen("home-all-states", driver.start().press(DOWN));
    }

    @Test
    void plainSigns() throws IOException {
        driver = new MenuDriver(home, new Look(Symbols.PLAIN, false, false, false), 80, 24);
        driver.addOneOfEach();
        assertScreen("home-plain-signs", driver.start().press(DOWN));
        assertThat(driver.screen()).matches("\\p{ASCII}*");
    }

    @Test
    void smallWindow() throws IOException {
        driver.resize(50, 14);
        driver.addOneOfEach();
        assertScreen("home-small", driver.start());
    }

    @Test
    void tooSmallWindow() throws IOException {
        driver.resize(49, 14);
        assertScreen("too-small", driver.start());
    }

    @Test
    void askBeforeStopping() throws IOException {
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.42);
        assertScreen("ask-to-stop", driver.start().press(DOWN).type("s"));
    }

    @Test
    void goals() throws IOException {
        driver.start();
        driver.menu.show(new GoalScreen(driver.menu, List.of(film()), Optional.empty()));
        assertScreen("goals", driver.pass());
    }

    /** The names of the keys are longer. */
    @Test
    void goalsWithPlainSigns() throws IOException {
        driver = new MenuDriver(home, new Look(Symbols.PLAIN, false, false, false), 80, 24);
        driver.start();
        driver.menu.show(new GoalScreen(driver.menu, List.of(film()), Optional.empty()));
        assertThat(driver.pass().screen()).contains("card on", "X  FFmpeg", "Esc  back");
        assertThat(driver.type("g").screen()).contains("card off", "X  FFmpeg", "Esc  back");
    }

    @Test
    void streaming() throws IOException {
        MediaSummary media = driver.service.media;
        driver.service.media = new MediaSummary(
                media.length(), Optional.of(new MediaSummary.Frame(3840, 2160, true)), 2, 1, 1, media.sizeBytes(),
                Optional.empty());
        driver.start();
        driver.menu.show(new GoalScreen(driver.menu, List.of(film()), Optional.empty()));
        assertScreen("streaming", driver.press(Key.Special.UP, Key.Special.UP, Key.Special.UP));
    }

    /** Everything that is said about the result matters more than space. */
    @Test
    void streamingWithAllNotes() throws IOException {
        MediaSummary media = driver.service.media;
        driver.service.media = new MediaSummary(
                media.length(), Optional.of(new MediaSummary.Frame(3840, 2160, true)), 2, 1, 1, media.sizeBytes(),
                Optional.empty());
        driver.start();
        driver.menu.show(new GoalScreen(driver.menu, List.of(film()), Optional.empty()));
        driver.press(Key.Special.UP, Key.Special.UP, Key.Special.UP).type("g");

        assertThat(driver.screen()).contains("graphics card", "master.m3u8", "left out", "HDR");
    }

    @Test
    void showsTheSelectedGoalInASmallWindow() throws IOException {
        driver.resize(50, 14);
        driver.start();
        driver.menu.show(new GoalScreen(driver.menu, List.of(film()), Optional.empty()));

        assertThat(driver.pass().screen()).containsPattern("▌ +\\S");
        for (int i = 0; i < Recipe.values().length + Goal.values().length; i++) {
            assertThat(driver.press(Key.Special.UP).screen()).containsPattern("▌ +\\S");
        }
    }

    @Test
    void showsWhatIsTypedAndTheStartInASmallWindow() {
        driver.resize(50, 14);

        assertThat(show(Recipe.PART, film()).press(DOWN).type("1:02:03").screen()).contains("1:02:03");
        assertThat(driver.press(DOWN, DOWN, DOWN, DOWN).screen()).containsPattern("▌ +Start");
    }

    @Test
    void sound() throws IOException {
        assertScreen("sound", show(Recipe.SOUND, film()));
    }

    @Test
    void pictures() throws IOException {
        assertScreen("pictures", show(Recipe.PICTURES, film()).press(DOWN));
    }

    @Test
    void part() throws IOException {
        assertScreen("part", show(Recipe.PART, film()).press(DOWN).type("5:00"));
    }

    @Test
    void join() throws IOException {
        Picked silent = new Picked("/films/a film with a very long name that nobody can read at once.mov",
                new MediaSummary(
                        Optional.of(Duration.ofSeconds(90)), Optional.of(new MediaSummary.Frame(1280, 720, true)), 0,
                        1, 0, Optional.empty(), Optional.empty()),
                Path.of("/films"));
        assertScreen("join", show(Recipe.JOIN, film(), silent, film()).press(DOWN).type("g"));
    }

    /** 50 films don't fit. The selected one is always visible, and what is made too. */
    @Test
    void joinManyFilms() {
        Picked[] films = Stream.generate(this::film).limit(50).toArray(Picked[]::new);
        assertThat(show(Recipe.JOIN, films).press(Key.Special.UP).screen())
                .containsPattern("▌ +50 ")
                .contains("holiday-joined", "1920x1080 like the first one", "Esc  back");
    }

    private MenuDriver show(Recipe recipe, Picked... inputs) {
        driver.start();
        driver.menu.show(recipe.open(
                driver.menu, List.of(inputs), Optional.empty(), new HomeScreen(driver.menu)));
        return driver.pass();
    }

    @Test
    void ownSettings() throws IOException {
        driver.start();
        driver.menu.show(new ChooseScreen(
                driver.menu, List.of(film()), Optional.empty(), EncodeOn.PROCESSOR, new HomeScreen(driver.menu)));
        assertScreen("own-settings", driver.pass());
    }

    @Test
    void ffmpegOptions() throws IOException {
        driver.start();
        Before before = new Before(
                new Settings.Options(List.of("-metadata", "title=My film")), Optional.of(".mp4"), Optional.empty());
        driver.menu.show(new OptionsScreen(
                driver.menu, List.of(film()), Optional.of(before), new HomeScreen(driver.menu)));
        assertScreen("ffmpeg-options", driver.pass());
    }

    @Test
    void detailsWhileRunning() throws IOException {
        driver.addJob(JobStatus.RUNNING, "holiday.mkv", 0.42);
        assertScreen("details-running", driver.start().press(DOWN, ENTER));
    }

    @Test
    void detailsOfAFailure() throws IOException {
        driver.addJob(JobStatus.FAILED, "holiday.mkv", 0);
        driver.service.errors.add("[in#0] Error opening input: Invalid data found when processing input");
        driver.service.errors.add("Error opening input files: Invalid data found when processing input");
        assertScreen("details-failed", driver.start().press(DOWN, ENTER));
    }

    @Test
    void allJobs() throws IOException {
        for (int i = 1; i <= 40; i++) {
            driver.addJob(JobStatus.COMPLETED, "film " + i + ".mkv", 1);
        }
        assertScreen("home-many", driver.start());
        assertScreen("all-jobs", driver.press(Key.Special.UP, Key.Special.UP, ENTER));
    }

    @Test
    void more() throws IOException {
        driver.start();
        String screen = driver.press(Key.Special.UP, ENTER).screen();
        // The folder of the log and the version of the build change.
        assertThat(screen).contains("Stop all jobs", "today at 09:00, process 4711", "FFmpeg 9.1", "2 jobs");
    }

    @Test
    void help() throws IOException {
        assertScreen("help", driver.start().press(Key.Special.UP, ENTER, DOWN, DOWN, DOWN, ENTER));
    }

    @Test
    void stoppedService() throws IOException {
        driver.start();
        driver.service.isRunning = false;
        assertScreen("service-stopped", driver.pass());
        assertThat(driver.press(ENTER).screen()).contains("Nothing to do yet");
    }

    @Test
    void crashedService() {
        driver.start();
        driver.service.isRunning = false;
        driver.service.hasCrashed = true;
        assertThat(driver.pass().screen()).contains("service ended", "ended unexpectedly", "Start the service again");
    }

    @Test
    void interruptedJobs() {
        driver.service.startResult = StartResult.STARTED;
        driver.service.interrupted = 1;
        driver.service.jobs.add(interrupted(8));
        assertThat(driver.start().screen())
                .contains("! interrupted", "1 job was interrupted: choose it and press R.");
        assertThat(driver.press(DOWN).screen()).contains("R  run again").doesNotContain("ended unexpectedly");

        assertThat(driver.press(ENTER).screen())
                .contains("The service ended before the job did. The file may be incomplete.")
                .contains("Started    today at 09:00");
        driver.service.writer = new Writer.Process(18244);
        assertThat(driver.pass().screen()).contains("FFmpeg is still writing the file", "18244");
        driver.service.writer = new Writer.Unknown();
        assertThat(driver.pass().screen()).contains("may still be writing it: check that yourself");
        driver.service.writer = new Writer.Nobody();
        driver.service.settings = new Settings.Streaming();
        assertThat(driver.pass().screen()).contains("The folder can't be played.");
    }

    /** The service was running already, so somebody else has been told. */
    @Test
    void interruptedJobsAreReportedOnlyByWhoStartsTheService() {
        driver.service.interrupted = 2;
        assertThat(driver.start().screen()).doesNotContain("ended unexpectedly");
    }

    @Test
    void damagedAndUnsavedList() {
        driver.service.startResult = StartResult.STARTED;
        driver.service.damagedList = Optional.of("/home/jobs-damaged.dat");
        assertThat(driver.start().screen()).contains("The saved list was damaged", "Kept: jobs-damaged.dat");
        driver.press(DOWN);
        driver.service.isListSaved = false;
        assertThat(driver.pass().screen()).contains("The list can't be saved, so no job starts.");
    }

    private JobRow interrupted(long number) {
        return new JobRow(
                number, "holiday.mkv", JobStatus.INTERRUPTED, Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(driver.service.startedAt), Optional.of(driver.service.startedAt),
                Optional.empty());
    }

    @Test
    void otherVersion() throws IOException {
        driver.start();
        driver.service.problem = Optional.of(new ServiceException(
                Problem.OTHER_VERSION, "The service is version 2, but this is 1. Restart the service.",
                Optional.of(new Greeting("2", "run", 4711, MenuDriver.NOON)), null));
        assertScreen("other-version", driver.pass());
    }

    @Test
    void noAnswer() throws IOException {
        driver.start();
        driver.service.problem = Optional.of(new ServiceException(
                Problem.NO_ANSWER, "The service doesn't answer. Wait a moment and try again.",
                driver.service.service(), null));
        assertScreen("no-answer", driver.pass());
    }

    private Picked film() {
        return new Picked("/films/holiday.mkv", driver.service.media, Path.of("/films"));
    }

    private static void assertScreen(String name, MenuDriver driver) throws IOException {
        String file = name + ".txt";
        // Paths have other separators on other systems.
        String actual = driver.screen().replace('\\', '/');
        try (InputStream in = ScreensTest.class.getResourceAsStream(file)) {
            String expected = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            if (!actual.equals(expected)) {
                Files.createDirectories(DIFFERENT);
                Files.writeString(DIFFERENT.resolve(file), actual);
            }
            assertThat(actual).as(file).isEqualTo(expected);
        }
    }
}
