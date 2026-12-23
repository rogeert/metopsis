package com.metopsis.core;

import static org.junit.jupiter.api.Assumptions.abort;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The FFmpeg on this computer, for the tests that need a real one. Without it they are skipped, or fail with {@code
 * -Dmetopsis.requireFFmpeg=true}.
 */
final class InstalledFFmpeg {

    private InstalledFFmpeg() {}

    static FFmpeg get() {
        try {
            return FFmpeg.find();
        } catch (FFmpegUnavailableException e) {
            if (Boolean.getBoolean("metopsis.requireFFmpeg")) {
                throw e;
            }
            return abort("needs FFmpeg: " + e.getMessage());
        }
    }

    /** Runs FFmpeg directly to make a test file, so that a test doesn't rely on the code it checks. */
    static void generate(Path folder, String... arguments) throws InterruptedException {
        List<String> commandLine = new ArrayList<>();
        commandLine.add(BinaryFinder.find(System::getenv).ffmpeg().toString());
        commandLine.addAll(List.of("-hide_banner", "-loglevel", "level+error", "-nostdin", "-y"));
        commandLine.addAll(List.of(arguments));
        try {
            Path log = Files.createTempFile(folder, "generate", ".log");
            Process process = new ProcessBuilder(commandLine)
                    .directory(folder.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile())
                    .start();
            if (!process.waitFor(Duration.ofSeconds(30))) {
                new StopSequence(process, commandLine.getFirst()).run(Duration.ZERO);
                throw new IllegalStateException("Making the test file took too long: " + Files.readString(log));
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Could not make the test file: " + Files.readString(log));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A film with a beep, a click and noise between silence, like a voice for an encoder. */
    static Path voice(Path file, int sampleRate) throws Exception {
        generate(file.getParent(), "-f", "lavfi", "-i", "testsrc2=s=320x180:r=25:d=3", "-f", "lavfi", "-i",
                "aevalsrc='sin(2764*t)*between(t,1,1.2)+between(t,1.6,1.6005)+(random(0)*2-1)*between(t,2,2.2)':d=3:s="
                        + sampleRate,
                "-c:v", "libx264", "-c:a", "flac", file.getFileName().toString());
        return file;
    }
}
