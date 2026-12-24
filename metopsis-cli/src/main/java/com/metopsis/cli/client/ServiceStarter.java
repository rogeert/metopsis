package com.metopsis.cli.client;

import com.metopsis.cli.protocol.Answer;
import com.metopsis.cli.protocol.Home;
import com.metopsis.cli.protocol.PrivateFolder;
import com.metopsis.cli.protocol.Request;
import com.metopsis.cli.protocol.ServiceExit;
import com.metopsis.cli.protocol.UnsafeFolderException;
import com.metopsis.cli.service.ServiceMain;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** Starts the service as a process of its own, which goes on when the client ends. */
final class ServiceStarter {

    static final Duration START_LIMIT = Duration.ofSeconds(10);

    /** The engine can need about 25 seconds until all jobs have ended. */
    private static final Duration END_LIMIT = Duration.ofSeconds(40);

    private static final Duration PAUSE = Duration.ofMillis(20);

    private static final String JAVA_HOME = "java.home";
    private static final String CLASS_PATH = "java.class.path";
    private static final String NATIVE_ACCESS = "--enable-native-access=ALL-UNNAMED";

    /** Java without a console window, on Windows only; and the usual one. */
    private static final List<String> JAVA_NAMES = List.of("javaw.exe", "java");

    private final Home home;
    private final StartOptions options;
    private final Duration startLimit;

    /** @param startLimit how long a new service may take until it answers */
    ServiceStarter(Home home, StartOptions options, Duration startLimit) {
        this.home = home;
        this.options = options;
        this.startLimit = startLimit;
    }

    StartResult start(Connection connection) throws ServiceException {
        Instant limit = Instant.now().plus(startLimit);
        Process started = null;
        boolean isStopping = false;
        boolean hasHungUp = false;
        StartResult result = StartResult.WAS_RUNNING;
        while (Instant.now().isBefore(limit)) {
            try {
                Answer.ServiceState state = connection.ask(new Request.State());
                if (!state.stopping() && isSettled(connection, started)) {
                    return result;
                }
                if (state.stopping() && !isStopping) {
                    isStopping = true;
                    limit = Instant.now().plus(END_LIMIT);
                }
            } catch (ServiceException e) {
                if (e.problem() == Problem.NO_ANSWER && (isStopping || !hasHungUp)) {
                    // A service that ends can hang up in the middle.
                    hasHungUp = true;
                    pause();
                    continue;
                }
                if (e.problem() != Problem.NOT_RUNNING) {
                    throw e;
                }
                if (started == null) {
                    result = StartResult.STARTED;
                    started = launch();
                } else if (!started.isAlive()) {
                    ServiceExit exit = ServiceExit.of(started.exitValue());
                    if (exit != ServiceExit.ALREADY_RUNNING) {
                        throw Explanations.notStarted(exit, home);
                    }
                    // Another one was faster and answers soon, or is about to end. Then it is our turn again.
                    started = null;
                }
            }
            pause();
        }
        throw Explanations.notStarted(ServiceExit.FAILED, home);
    }

    /**
     * Whether the process that was started here is the service or has ended, because another one was faster. A slow one
     * could otherwise become the service later, when the user has already stopped the faster one.
     */
    private static boolean isSettled(Connection connection, Process started) {
        return started == null
                || !started.isAlive()
                || connection.service().filter(greeting -> greeting.process() == started.pid()).isPresent();
    }

    private Process launch() throws ServiceException {
        try {
            PrivateFolder.prepare(home.folder());
            ProcessBuilder builder = new ProcessBuilder(command());
            // Without it, the service would use the folder of this program's environment, which can be another one.
            builder.environment().put(Home.VARIABLE, home.folder().toString());
            return builder.directory(home.folder().toFile())
                    .redirectInput(ProcessBuilder.Redirect.from(emptyInput()))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (UnsafeFolderException e) {
            throw Explanations.unsafeFolder(home);
        } catch (IOException e) {
            throw Explanations.noAccess(home);
        }
    }

    private List<String> command() {
        String maxRunning = options.maxRunning().isPresent() ? String.valueOf(options.maxRunning().getAsInt()) : "";
        String ffmpegFolder =
                options.ffmpegFolder().map(folder -> folder.toAbsolutePath().toString()).orElse("");
        return List.of(
                java().toString(), NATIVE_ACCESS, "-cp", fullClassPath(), ServiceMain.class.getName(),
                orNothing(maxRunning), orNothing(ffmpegFolder));
    }

    /** Windows drops empty arguments, so a dash stands for them. */
    private static String orNothing(String value) {
        return value.isEmpty() ? ServiceMain.NOT_NAMED : value;
    }

    private static Path java() {
        Path folder = Path.of(System.getProperty(JAVA_HOME), "bin");
        return JAVA_NAMES.stream().map(folder::resolve).filter(Files::exists).findFirst()
                .orElseGet(() -> folder.resolve(JAVA_NAMES.getLast()));
    }

    /** The service runs in another folder, so relative paths would lead nowhere. */
    private static String fullClassPath() {
        return Arrays.stream(System.getProperty(CLASS_PATH).split(File.pathSeparator))
                .map(entry -> Path.of(entry).toAbsolutePath().toString())
                .collect(Collectors.joining(File.pathSeparator));
    }

    private static File emptyInput() {
        return new File(File.separatorChar == '\\' ? "NUL" : "/dev/null");
    }

    private static void pause() throws ServiceException {
        try {
            Thread.sleep(PAUSE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceException(Problem.NOT_STARTED, "Starting the service was interrupted.");
        }
    }
}
