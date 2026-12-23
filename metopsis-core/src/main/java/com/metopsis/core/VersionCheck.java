package com.metopsis.core;

import com.metopsis.core.BinaryFinder.Binaries;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Asks a tool for its version, and checks that Metopsis can work with it. */
final class VersionCheck {

    static final Version OLDEST_SUPPORTED = new Version(6, 1);

    private static final Logger LOG = LoggerFactory.getLogger(VersionCheck.class);

    private VersionCheck() {}

    /**
     * Checks both tools.
     *
     * @return the version of FFmpeg as it states it, such as {@code 9.1-essentials_build}
     * @throws FFmpegUnavailableException if a tool doesn't work or is too old
     */
    static String check(Binaries binaries) {
        return check(binaries, executable -> List.of(executable.toString(), Flag.VERSION.text()));
    }

    /** With the command that asks for the version, so that tests can use another program. */
    static String check(Binaries binaries, Function<Path, List<String>> question) {
        String version = check(Tool.FFMPEG, binaries.ffmpeg(), question);
        check(Tool.FFPROBE, binaries.ffprobe(), question);
        return version;
    }

    private static String check(Tool tool, Path executable, Function<Path, List<String>> question) {
        return accept(executable, ask(tool, executable, question.apply(executable), CapturedProcess.LIMIT));
    }

    static String accept(Path executable, String version) {
        Optional<Version> release = Version.parse(version);
        if (release.isEmpty()) {
            LOG.warn("{} has the version {}, which is not a release. Metopsis needs {} or later.", executable, version,
                    OLDEST_SUPPORTED);
        } else if (release.get().compareTo(OLDEST_SUPPORTED) < 0) {
            throw new FFmpegUnavailableException(executable + " has version " + version + ", but Metopsis needs "
                    + OLDEST_SUPPORTED + " or later.\nInstall a newer FFmpeg.");
        }
        return version;
    }

    static String ask(Tool tool, Path executable, List<String> commandLine, Duration limit) {
        CapturedProcess answer = run(executable, commandLine, limit);
        return tool.versionIn(answer.output())
                .filter(version -> answer.exit().isClean())
                .orElseThrow(() -> new FFmpegUnavailableException(executable + " did not tell its version (exit code "
                        + answer.exit().code() + ").\nCheck that it is " + tool.toolName()
                        + " and runs in a terminal."));
    }

    private static CapturedProcess run(Path executable, List<String> commandLine, Duration limit) {
        try {
            return CapturedProcess.run(commandLine, limit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FFmpegUnavailableException(
                    "Interrupted while asking " + executable + " for its version.\nTry again.", e);
        } catch (TimeoutException e) {
            throw new FFmpegUnavailableException(executable + " did not tell its version within " + limit.toSeconds()
                    + " seconds.\nCheck that it runs in a terminal.", e);
        }
    }
}
