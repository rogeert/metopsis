package com.metopsis.cli.client;

import com.metopsis.cli.protocol.Cut;
import com.metopsis.cli.protocol.EncodeOn;
import com.metopsis.cli.protocol.JobRow;
import com.metopsis.cli.protocol.Writer;
import com.metopsis.core.FFmpeg;
import com.metopsis.core.FFmpegCommand;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.metopsis.cli.InstalledFFmpeg;
import com.metopsis.cli.TestMedia;
import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Greeting;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.IfTaken;
import com.metopsis.cli.protocol.JobStatus;
import com.metopsis.cli.protocol.NewJob;
import com.metopsis.cli.protocol.PrivateFolder;
import com.metopsis.cli.protocol.Refusal;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.Settings;
import com.metopsis.cli.protocol.Wire;
import com.metopsis.cli.service.Rights;
import com.metopsis.cli.service.ServiceMain;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Starts the real process in a temporary folder and talks to it. Each test ends its service by asking it to. */
@Timeout(90)
class RealServiceTest {

    @TempDir
    private Path folder;

    private Home home;
    private ServiceClient client;

    @BeforeEach
    void prepare() {
        Rights.requireOrdinary();
        InstalledFFmpeg.orSkip();
        home = new Home(folder.resolve("home"));
        client = new ServiceClient(home, StartOptions.NONE);
    }

    @AfterEach
    void stopService() throws Exception {
        if (client == null) {
            return;
        }
        Optional<ProcessHandle> process = client.service().map(Greeting::process).flatMap(ProcessHandle::of);
        try {
            client.ask(new Request.StopService(true));
        } catch (ServiceException e) {
            assertThat(e.problem()).isEqualTo(Problem.NOT_RUNNING);
        }
        if (process.isPresent()) {
            process.get().onExit().get();
        }
    }

    @Test
    void startsOnceAndLeavesNothingBehind() throws Exception {
        assertThat(problemOf(new Request.State())).isEqualTo(Problem.NOT_RUNNING);
        assertThat(client.start()).isEqualTo(StartResult.STARTED);
        assertThat(client.start()).isEqualTo(StartResult.WAS_RUNNING);
        assertThat(home.state()).as("the service uses the folder of its client").exists();
        long process = client.service().orElseThrow().process();

        assertThat(client.ask(new Request.StopService(false)).jobs()).isZero();
        ProcessHandle.of(process).ifPresent(handle -> handle.onExit().join());

        assertThat(problemOf(new Request.State())).isEqualTo(Problem.NOT_RUNNING);
        assertThat(client.hasCrashed()).isFalse();
        assertThat(home.socket()).doesNotExist();
    }

    /** Twenty programs at once can take longer than the usual limit on a busy computer. */
    @Test
    void manyStartsAtOnceGiveOneService() throws Exception {
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> runs = IntStream.range(0, 20)
                    .mapToObj(_ -> executor.submit(() -> {
                        ServiceClient own = new ServiceClient(home, StartOptions.NONE, Duration.ofMinutes(1));
                        own.start();
                        return own.ask(new Request.Jobs()).run();
                    }))
                    .toList();
            assertThat(runs).extracting(Future::get).doesNotContainNull().containsOnly(runs.getFirst().get());
        }
    }

    @Test
    void aNewServiceStartsAfterOneThatIsEnding() throws Exception {
        client.start();
        String first = client.ask(new Request.Jobs()).run();
        client.ask(new Request.StopService(true));

        assertThat(client.start()).isEqualTo(StartResult.STARTED);

        assertThat(client.ask(new Request.Jobs()).run()).isNotEqualTo(first);
    }

    @Test
    void noticesAServiceThatWasKilled() throws Exception {
        kill(launch());

        assertThat(client.hasCrashed()).isTrue();
        assertThat(client.start()).isEqualTo(StartResult.STARTED);
        assertThat(client.hasCrashed()).isFalse();
        assertThat(client.ask(new Request.Jobs()).interrupted()).isZero();
    }

    /** FFmpeg goes on for the 8 seconds that its film takes, and nobody ends it. */
    @Test
    void jobsSurviveAServiceThatWasKilled() throws Exception {
        Path film = TestMedia.film(InstalledFFmpeg.orSkip(), folder.resolve("film.mkv"), "320x180", 8);
        Settings realTime = new Settings.Options(List.of("-vf", "realtime", "-preset", "ultrafast"));
        Process service = launch();
        for (String output : List.of("1.mkv", "2.mkv", "3.mkv")) {
            client.ask(new Request.Submit(new NewJob(
                    film.toString(), folder.resolve(output).toString(), IfTaken.REFUSE, realTime, Optional.empty())));
        }
        awaitProgressOfFirstTwo();
        kill(service);

        client.start();

        Answer.JobList list = jobsOnceTheLastHadItsTurn();
        assertThat(list.interrupted()).isEqualTo(2);
        assertThat(list.jobs()).extracting(JobRow::state)
                .containsExactly(JobStatus.INTERRUPTED, JobStatus.INTERRUPTED, JobStatus.RUNNING);
        assertThat(details(list, 1).writer()).isInstanceOf(Writer.Process.class);
        while (!details(list, 1).writer().equals(new Writer.Nobody())
                || !details(list, 2).writer().equals(new Writer.Nobody())
                || !details(list, 3).row().state().isFinished()) {
            Thread.sleep(100);
        }
        assertThat(details(list, 3).row().state()).isEqualTo(JobStatus.COMPLETED);
        assertThat(details(list, 1).row().state()).isEqualTo(JobStatus.INTERRUPTED);
    }

    /** By then the list on the disk names their FFmpeg. Without that, a new service can't tell who writes. */
    private void awaitProgressOfFirstTwo() throws Exception {
        while (!client.ask(new Request.Jobs()).jobs().stream().limit(2)
                .allMatch(job -> job.time().filter(Duration::isPositive).isPresent())) {
            Thread.sleep(20);
        }
    }

    /** A new service answers before its first job has had its turn. */
    private Answer.JobList jobsOnceTheLastHadItsTurn() throws Exception {
        Answer.JobList list = client.ask(new Request.Jobs());
        while (list.jobs().getLast().state() == JobStatus.WAITING) {
            Thread.sleep(20);
            list = client.ask(new Request.Jobs());
        }
        return list;
    }

    private Answer.JobDetails details(Answer.JobList list, long number) throws ServiceException {
        return client.ask(new Request.Details(list.run(), number));
    }

    /** Only Linux and macOS can ask a process to end. That is what they do when they shut down. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void jobsSurviveTheShutdownOfTheSystem() throws Exception {
        Path film = TestMedia.film(InstalledFFmpeg.orSkip(), folder.resolve("film.mkv"), "320x180", 6);
        Process service = launch();
        Settings slow = new Settings.Options(List.of(TestMedia.slowOptions()));
        for (String output : List.of("1.mkv", "2.mkv", "3.mkv")) {
            client.ask(new Request.Submit(new NewJob(
                    film.toString(), folder.resolve(output).toString(), IfTaken.REFUSE, slow, Optional.empty())));
        }
        service.destroy();
        service.waitFor();

        client.start();

        Answer.JobList list = jobsOnceTheLastHadItsTurn();
        assertThat(list.interrupted()).isEqualTo(2);
        assertThat(list.jobs()).extracting(JobRow::state)
                .containsExactly(JobStatus.INTERRUPTED, JobStatus.INTERRUPTED, JobStatus.RUNNING);
    }

    @Test
    void saysWhyAListCantBeUsed() throws Exception {
        PrivateFolder.prepare(home.folder());
        byte[] newer = {'M', 'T', 'P', 'J', 0, 0, 0, 99};
        Files.write(home.jobs(), newer);

        assertThatExceptionOfType(ServiceException.class).isThrownBy(client::start)
                .withMessageContaining("from a newer version of Metopsis: " + home.jobs());
        assertThat(home.jobs()).hasBinaryContent(newer);

        Files.write(home.jobs(), new byte[] {1, 2, 3});
        client.start();
        assertThat(client.ask(new Request.Jobs()).damagedList())
                .contains(home.folder().resolve("jobs-damaged.dat").toString());
    }

    /** Starts a service whose process this test holds. */
    private Process launch() throws Exception {
        PrivateFolder.prepare(home.folder());
        ProcessBuilder builder = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED", "-cp",
                System.getProperty("java.class.path"), ServiceMain.class.getName(), ServiceMain.NOT_NAMED,
                ServiceMain.NOT_NAMED);
        builder.environment().put(Home.VARIABLE, home.folder().toString());
        Process process = builder
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            while (!isAnswering()) {
                assertThat(process.isAlive()).isTrue();
                Thread.sleep(20);
            }
            return process;
        } catch (Exception | AssertionError e) {
            kill(process);
            throw e;
        }
    }

    /** Ends exactly this process, and not what it started. */
    private static void kill(Process process) throws InterruptedException {
        process.destroyForcibly().waitFor();
    }

    @Test
    void anOrderlyEndIsNeverTakenForACrash() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(client.start()).isEqualTo(StartResult.STARTED);
            client.ask(new Request.StopService(true));
        }
    }

    @Test
    void recognisesAServiceOfAnotherVersion() throws Exception {
        PrivateFolder.prepare(home.folder());
        try (ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
            server.bind(UnixDomainSocketAddress.of(home.socket()));
            FutureTask<Void> greeting = new FutureTask<>(() -> {
                try (SocketChannel channel = server.accept();
                        OutputStream out = Channels.newOutputStream(channel)) {
                    Wire.sendGreeting(out, new Greeting("another", "run", 1, Instant.now()));
                }
                return null;
            });
            Thread.ofVirtual().start(greeting);

            assertThat(problemOf(new Request.Jobs())).isEqualTo(Problem.OTHER_VERSION);
            greeting.get();
        }
        Files.delete(home.socket());
    }

    @Test
    void runsAJobAndStopsItWithTheService() throws Exception {
        Path film = TestMedia.film(InstalledFFmpeg.orSkip(), folder.resolve("film.mkv"), "320x180", 20);
        client.start();
        Answer.Probed probed = client.ask(new Request.Probe(film.toString()));
        assertThat(probed.media().soundTracks()).isEqualTo(1);
        Answer.Added added = client.ask(new Request.Submit(new NewJob(
                film.toString(), folder.resolve("new.mp4").toString(), IfTaken.NUMBER,
                new Settings.Options(List.of(TestMedia.slowOptions())), probed.media().length())));
        assertThat(added.state()).isEqualTo(JobStatus.RUNNING);
        assertThatExceptionOfType(ServiceException.class)
                .isThrownBy(() -> client.ask(new Request.Probe(folder.resolve("none.mkv").toString())))
                .withMessage("FFmpeg can't read it: No such file or directory");
        assertThatExceptionOfType(ServiceException.class)
                .isThrownBy(() -> client.ask(new Request.Probe(added.output())))
                .matches(e -> e.isFor(Refusal.INPUT_UNFINISHED));
        String run = client.ask(new Request.Jobs()).run();
        while (client.ask(new Request.Details(run, 1)).row().time().filter(Duration::isPositive).isEmpty()) {
            Thread.sleep(50);
        }

        assertThatExceptionOfType(ServiceException.class)
                .isThrownBy(() -> client.ask(new Request.StopJob("another run", 1)))
                .matches(e -> e.isFor(Refusal.UNKNOWN_JOB));
        assertThatExceptionOfType(ServiceException.class)
                .isThrownBy(() -> client.ask(new Request.StopService(false)))
                .matches(e -> e.isFor(Refusal.JOBS_UNFINISHED));
        long process = client.service().orElseThrow().process();
        assertThat(client.ask(new Request.StopService(true)).jobs()).isEqualTo(1);
        ProcessHandle.of(process).ifPresent(handle -> handle.onExit().join());

        assertThat(InstalledFFmpeg.orSkip().probe(folder.resolve("new.mp4")).duration()).isPresent();
        assertThat(home.log()).content()
                .contains("Job 1 was added.", "Job 1 ended: STOPPED.", "The service has ended.")
                .doesNotContain("film.mkv", "new.mp4");
    }

    /** Names can be private. Core warns about these films with their name. */
    @Test
    void theLogNamesNoFileOfARecipe() throws Exception {
        FFmpeg ffmpeg = InstalledFFmpeg.orSkip();
        Path film = folder.resolve("private.mkv");
        Path text = Files.writeString(folder.resolve("text.srt"), "1\n00:00:00,000 --> 00:00:01,000\nHello\n");
        ffmpeg.run(FFmpegCommand.raw(
                "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=2", "-i", text.toString(), "-c:v", "libx264",
                "-preset", "ultrafast", "-c:s", "srt",
                "-pix_fmt", "yuv420p", "-vf", "setparams=color_trc=smpte2084", film.toString()));
        client.start();

        Answer.Probed probed = client.ask(new Request.Probe(film.toString()));
        client.ask(new Request.Submit(new NewJob(
                film.toString(), folder.resolve("secret.jpg").toString(), IfTaken.REFUSE,
                new Settings.OnePicture(Optional.empty(), Optional.empty()), Optional.empty())));
        client.ask(new Request.Submit(new NewJob(
                film.toString(), folder.resolve("secret.mp4").toString(), IfTaken.REFUSE,
                new Settings.Trim(Duration.ZERO, Optional.empty(), Cut.EXACT, EncodeOn.PROCESSOR), Optional.empty())));
        client.ask(new Request.StopService(true));

        assertThat(probed.media().subtitleTracks()).as("core warns about it").isPositive();
        assertThat(probed.media().picture().orElseThrow().hdr()).as("core warns about it").isTrue();
        assertThat(home.log()).content().contains("Job 1 was added.", "Job 2 was added.")
                .doesNotContain("private", "secret");
    }

    @Test
    void aSilentOrDamagedClientDisturbsNobody() throws Exception {
        client.start();
        try (SocketChannel silent = connect();
                SocketChannel damaged = connect()) {
            damaged.write(ByteBuffer.wrap(new byte[] {0, 0, 0, 1, 7}));

            assertThat(client.ask(new Request.State()).running()).isZero();
            ByteBuffer rest = ByteBuffer.allocate(1000);
            while (damaged.read(rest) >= 0) {
                assertThat(rest.hasRemaining()).as("the service hangs up after its greeting").isTrue();
            }
            assertThat(silent.isOpen()).isTrue();
        }
    }

    @Test
    void saysWhyItCannotStart() {
        client = new ServiceClient(home, new StartOptions(Optional.of(folder), OptionalInt.empty()));

        assertThatExceptionOfType(ServiceException.class)
                .isThrownBy(client::start)
                .matches(e -> e.problem() == Problem.NO_FFMPEG);
    }

    @Test
    void saysThatThePathOfItsFolderIsTooLong() {
        client = new ServiceClient(new Home(folder.resolve("long".repeat(30))), StartOptions.NONE);

        assertThatExceptionOfType(ServiceException.class)
                .isThrownBy(client::start)
                .withMessageContaining("The path may be too long");
    }

    private SocketChannel connect() throws Exception {
        SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
        channel.connect(UnixDomainSocketAddress.of(home.socket()));
        return channel;
    }

    private boolean isAnswering() {
        try {
            client.ask(new Request.State());
            return true;
        } catch (ServiceException e) {
            return false;
        }
    }

    private Problem problemOf(Request<?> request) {
        try {
            client.ask(request);
            throw new AssertionError("The service runs.");
        } catch (ServiceException e) {
            return e.problem();
        }
    }
}
