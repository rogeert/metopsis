package com.metopsis.core;

import java.nio.file.Path;
import java.text.ParseException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.TimeoutException;

/** Runs ffprobe and reads its answer. */
final class Prober {

    private static final String JSON = "json";

    private final Path ffprobe;
    private final Duration limit;

    Prober(Path ffprobe) {
        this(ffprobe, CapturedProcess.LIMIT);
    }

    Prober(Path ffprobe, Duration limit) {
        this.ffprobe = ffprobe;
        this.limit = limit;
    }

    static List<String> arguments(String target) {
        return List.of(
                Flag.HIDE_BANNER.text(),
                Flag.LOG_LEVEL.text(),
                LogLevel.ERROR.argument(),
                Flag.PRINT_FORMAT.text(),
                JSON,
                Flag.SHOW_FORMAT.text(),
                Flag.SHOW_STREAMS.text(),
                Flag.SHOW_CHAPTERS.text(),
                Flag.INPUT.text(),
                target);
    }

    MediaInfo probe(String target) throws InterruptedException {
        List<String> commandLine = new ArrayList<>(List.of(ffprobe.toString()));
        commandLine.addAll(arguments(target));
        return read(target, commandLine);
    }

    /** Runs a complete command line, so that tests can use another program. */
    MediaInfo read(String target, List<String> commandLine) throws InterruptedException {
        CapturedProcess answer;
        try {
            answer = CapturedProcess.run(commandLine, limit);
        } catch (TimeoutException e) {
            throw new FFmpegFailedException(
                    "ffprobe did not finish reading " + target + " within " + limit.toSeconds()
                            + " seconds, so it was stopped.\nCheck that the file or server can be reached.",
                    OptionalInt.empty(),
                    List.of(),
                    commandLine,
                    e);
        }
        ProcessExit exit = answer.exit();
        if (!exit.isClean()) {
            String reason = exit.errors().isEmpty() ? "exit code " + exit.code() : exit.errors().getLast();
            throw new FFmpegFailedException(
                    "ffprobe could not read " + target + "\nReason: " + reason + "\n"
                            + FailureAdvice.forErrors(exit.errors()),
                    OptionalInt.of(exit.code()),
                    exit.errors(),
                    commandLine);
        }
        try {
            return MediaInfoMapper.map(answer.output());
        } catch (ParseException e) {
            throw new FFmpegFailedException(
                    "Metopsis could not understand what ffprobe said about " + target + "\nReason: " + e.getMessage()
                            + "\nPlease report this with the version of FFmpeg and the output of the command line in"
                            + " this exception.",
                    OptionalInt.of(exit.code()),
                    exit.errors(),
                    commandLine,
                    e);
        }
    }
}
