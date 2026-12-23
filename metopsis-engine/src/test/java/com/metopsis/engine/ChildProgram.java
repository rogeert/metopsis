package com.metopsis.engine;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** A program of its own, for what can't be tested inside the tests. It ends itself; the tests never end it. */
final class ChildProgram {

    private static final Duration LONGEST_LIFE = Duration.ofSeconds(40);

    private ChildProgram() {}

    /** What it printed, line by line. */
    static List<String> run(Class<?> main, Path folder, String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp",
                System.getProperty("java.class.path"),
                main.getName()));
        command.addAll(List.of(arguments));
        Process program = new ProcessBuilder(command)
                .directory(folder.toFile())
                .redirectErrorStream(true)
                .start();
        List<String> lines = program.inputReader().lines().toList();
        int exitCode = program.waitFor();
        if (exitCode != 0) {
            throw new IllegalStateException("Exit code " + exitCode + ": " + String.join("\n", lines));
        }
        return lines;
    }

    /** Every such program calls this first. An exit, not a halt, so that core still stops its FFmpeg. */
    static void endAfterLongestLife() {
        Thread.ofPlatform().daemon().start(() -> {
            try {
                Thread.sleep(LONGEST_LIFE);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            System.err.println("This program took too long.");
            System.exit(1);
        });
    }
}
