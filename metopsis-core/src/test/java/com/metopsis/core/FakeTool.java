package com.metopsis.core;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.LoggerFactory;
import org.slf4j.simple.SimpleLogger;

/** A real process that behaves like FFmpeg in the ways that matter, so that the tests need no FFmpeg. */
final class FakeTool {

    static final String READY = "ready";
    static final int FLOOD_LINES = 20_000;

    /** The end of every fake tool that nobody stops, so that a broken test leaves nothing behind for long. */
    private static final Duration LONGEST_LIFE = Duration.ofMinutes(1);

    enum Behaviour {
        /** Ends with the exit code in the first argument. */
        EXIT,
        /** Logs the second argument, and ends with the exit code in the first. */
        LOG_AND_EXIT,
        /** Logs a fatal line, but ends with exit code 0. */
        FATAL_WITH_SUCCESS,
        /** Writes far more than a pipe holds, to both streams. */
        FLOOD,
        /** Runs until it reads a q. */
        QUIT_ON_Q,
        /** Never ends by itself. */
        IGNORE_Q,
        /** Starts a child that never ends, prints its process ID, and never ends either. */
        IGNORE_Q_WITH_CHILD,
        /** Like the one before, but ends when it reads a q and leaves the child behind. */
        QUIT_ON_Q_WITH_CHILD,
        /** Reports two progress blocks, then runs until it reads a q. */
        PROGRESS_THEN_QUIT_ON_Q,
        /** Reports two progress blocks and ends. */
        PROGRESS,
        /** Does the same and ends with exit code 1. */
        PROGRESS_AND_FAIL,
        /** Starts a child that never ends, and ends itself a second later. */
        EXIT_WITH_CHILD,
        /** Keeps the file in its argument open and never ends. */
        HOLD_FILE,
        /** Starts such a child on its own streams, as a launcher does, and never ends. */
        HOLD_FILE_IN_CHILD,
        /** Prints each argument on its own line. */
        ECHO,
        /** Does the same and ends with exit code 1. */
        ECHO_AND_FAIL,
        /** Fails the way ffprobe does for a file that isn't there. */
        PROBE_MISSING_FILE,
        /** Prints whether log colours are off. */
        NO_COLOUR
    }

    private FakeTool() {}

    static List<String> command(Behaviour behaviour, String... arguments) {
        List<String> command = new ArrayList<>(java(FakeTool.class, List.of()));
        command.add(behaviour.name());
        command.addAll(List.of(arguments));
        return command;
    }

    /** The command line for a small JVM that runs {@code main}. */
    static List<String> java(Class<?> main, List<String> jvmOptions) {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        // FFmpeg writes UTF-8 everywhere, but Java on Windows doesn't.
        command.addAll(List.of("-Xshare:auto", "-XX:TieredStopAtLevel=1", "-Xmx64m", "-Dstdout.encoding=UTF-8"));
        command.addAll(jvmOptions);
        command.addAll(List.of("-cp", classPath(), main.getName()));
        return command;
    }

    private static String classPath() {
        return Stream.of(FakeTool.class, SupervisedProcess.class, LoggerFactory.class, SimpleLogger.class)
                .map(FakeTool::location)
                .distinct()
                .collect(Collectors.joining(System.getProperty("path.separator")));
    }

    private static String location(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        Thread.ofPlatform().daemon().start(FakeTool::endAfterLongestLife);
        String[] arguments = Arrays.copyOfRange(args, 1, args.length);
        switch (Behaviour.valueOf(args[0])) {
            case EXIT -> System.exit(Integer.parseInt(arguments[0]));
            case LOG_AND_EXIT -> {
                System.err.println(arguments[1]);
                System.exit(Integer.parseInt(arguments[0]));
            }
            case FATAL_WITH_SUCCESS -> System.err.println("[out#0 @ 0x1] [fatal] File 'a.mp4' already exists.");
            case FLOOD -> flood();
            case QUIT_ON_Q -> {
                System.out.println(READY);
                awaitQ();
            }
            case IGNORE_Q -> {
                System.out.println(READY);
                Thread.sleep(Long.MAX_VALUE);
            }
            case IGNORE_Q_WITH_CHILD -> {
                startChild();
                Thread.sleep(Long.MAX_VALUE);
            }
            case QUIT_ON_Q_WITH_CHILD -> {
                startChild();
                awaitQ();
            }
            case EXIT_WITH_CHILD -> {
                startChild();
                Thread.sleep(1000);
            }
            case HOLD_FILE -> {
                try (OutputStream file = Files.newOutputStream(Path.of(arguments[0]))) {
                    file.write(1);
                    System.out.println(READY);
                    Thread.sleep(Long.MAX_VALUE);
                }
            }
            case HOLD_FILE_IN_CHILD -> {
                new ProcessBuilder(command(Behaviour.HOLD_FILE, arguments)).inheritIO().start();
                Thread.sleep(Long.MAX_VALUE);
            }
            case PROGRESS_THEN_QUIT_ON_Q -> {
                reportProgress();
                awaitQ();
            }
            case PROGRESS -> reportProgress();
            case PROGRESS_AND_FAIL -> {
                reportProgress();
                System.exit(1);
            }
            case ECHO -> Arrays.stream(arguments).forEach(System.out::println);
            case ECHO_AND_FAIL -> {
                Arrays.stream(arguments).forEach(System.out::println);
                System.exit(1);
            }
            case PROBE_MISSING_FILE -> {
                System.out.println("{\n\n}");
                System.err.println("[error] file:none.mkv: No such file or directory");
                System.exit(1);
            }
            case NO_COLOUR -> System.out.println(System.getenv("AV_LOG_FORCE_NOCOLOR"));
        }
    }

    private static void endAfterLongestLife() {
        try {
            Thread.sleep(LONGEST_LIFE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        Runtime.getRuntime().halt(1);
    }

    private static void reportProgress() throws InterruptedException {
        System.out.println("frame=1\nout_time_us=1000000\nprogress=continue");
        // Otherwise a listener could get only the second one.
        Thread.sleep(500);
        System.out.println("frame=2\nout_time_us=2000000\nprogress=continue");
    }

    private static void awaitQ() throws IOException {
        int read = System.in.read();
        while (read != 'q' && read >= 0) {
            read = System.in.read();
        }
    }

    private static void startChild() throws IOException {
        Process child = new ProcessBuilder(command(Behaviour.IGNORE_Q)).start();
        child.getInputStream().read();
        System.out.println(child.pid());
        System.out.println(READY);
    }

    private static void flood() {
        String text = "x".repeat(100);
        for (int i = 0; i < FLOOD_LINES; i++) {
            System.out.println(text);
            System.err.println("[error] " + i);
        }
    }
}
