package com.metopsis.cli.menu;

import static org.assertj.core.api.Assertions.assertThat;

import com.metopsis.cli.client.Problem;
import com.metopsis.cli.client.ServiceException;
import com.metopsis.cli.client.StartResult;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.MediaSummary;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.engine.JobState;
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
        driver.addJob(JobState.RUNNING, "holiday.mkv", 0.42);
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
                media.length(), Optional.of(new MediaSummary.Frame(3840, 2160, true)), 2, 1, media.sizeBytes());
        driver.start();
        driver.menu.show(new GoalScreen(driver.menu, List.of(film()), Optional.empty()));
        assertScreen("streaming", driver.press(DOWN, DOWN, DOWN, DOWN));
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
        Before before = new Before(new Settings.Options(List.of("-metadata", "title=My film")), Optional.of(".mp4"));
        driver.menu.show(new OptionsScreen(
                driver.menu, List.of(film()), Optional.of(before), new HomeScreen(driver.menu)));
        assertScreen("ffmpeg-options", driver.pass());
    }

    @Test
    void detailsWhileRunning() throws IOException {
        driver.addJob(JobState.RUNNING, "holiday.mkv", 0.42);
        assertScreen("details-running", driver.start().press(DOWN, ENTER));
    }

    @Test
    void detailsOfAFailure() throws IOException {
        driver.addJob(JobState.FAILED, "holiday.mkv", 0);
        driver.service.errors.add("[in#0] Error opening input: Invalid data found when processing input");
        driver.service.errors.add("Error opening input files: Invalid data found when processing input");
        assertScreen("details-failed", driver.start().press(DOWN, ENTER));
    }

    @Test
    void allJobs() throws IOException {
        for (int i = 1; i <= 40; i++) {
            driver.addJob(JobState.COMPLETED, "film " + i + ".mkv", 1);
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
        assertScreen("help", driver.start().press(Key.Special.UP, ENTER, DOWN, DOWN, ENTER));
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
    void crashBeforeTheMenuOpened() {
        driver.service.startResult = StartResult.STARTED_AFTER_CRASH;
        assertThat(driver.start().screen()).contains("The list of jobs is lost");
        assertThat(driver.press(ENTER).screen()).contains("Nothing to do yet");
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
